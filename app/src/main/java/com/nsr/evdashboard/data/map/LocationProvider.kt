package com.nsr.evdashboard.data.map

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Looper
import android.util.Log
import androidx.core.content.ContextCompat
import com.google.android.gms.location.FusedLocationProviderClient
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import kotlinx.coroutines.channels.ProducerScope
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged

/**
 * Phone location and internet connectivity for the mini map (Requirements 9.3, 9.5).
 */
interface LocationProvider {

    /** `true` when ACCESS_FINE_LOCATION or ACCESS_COARSE_LOCATION is granted. Re-read on each access. */
    val hasLocationPermission: Boolean

    /**
     * Last known position, kept after updates stop and while offline so the panel can still show
     * coordinates (Requirement 9.5). `null` until a fix (or a cached fix) is available.
     */
    val lastKnownLocation: StateFlow<GeoPoint?>

    /**
     * Location updates every ≤ 2 seconds while collected (Requirement 9.3). The OS request is
     * registered on collection and removed when collection stops. The cached last location, if
     * any, is also emitted (unless a newer fix already arrived), so the map can center at once.
     * Fixes older than [lastKnownLocation] are dropped. Completes without emitting when permission is missing or location
     * services are unavailable; it never throws [SecurityException] to the collector.
     */
    val locations: Flow<GeoPoint>

    /**
     * Whether the default network currently provides validated internet access. Emits the current
     * state on collection, then each change.
     */
    val isOnline: Flow<Boolean>
}

/**
 * [LocationProvider] backed by [FusedLocationProviderClient] and
 * [ConnectivityManager.NetworkCallback].
 *
 * @param updateIntervalMillis requested update interval, 1..2000 ms.
 */
class FusedLocationProvider(
    context: Context,
    private val updateIntervalMillis: Long = DEFAULT_INTERVAL_MILLIS,
) : LocationProvider {

    init {
        require(updateIntervalMillis in 1..MAX_INTERVAL_MILLIS) {
            "updateIntervalMillis must be in 1..$MAX_INTERVAL_MILLIS, was $updateIntervalMillis"
        }
    }

    private val appContext: Context = context.applicationContext
    private val fusedClient: FusedLocationProviderClient =
        LocationServices.getFusedLocationProviderClient(appContext)
    private val connectivityManager: ConnectivityManager? =
        appContext.getSystemService(ConnectivityManager::class.java)

    private val _lastKnownLocation = MutableStateFlow<GeoPoint?>(null)
    override val lastKnownLocation: StateFlow<GeoPoint?> = _lastKnownLocation.asStateFlow()

    override val hasLocationPermission: Boolean
        get() = isGranted(Manifest.permission.ACCESS_FINE_LOCATION) ||
            isGranted(Manifest.permission.ACCESS_COARSE_LOCATION)

    // Permission is checked explicitly and SecurityException is caught (permission can be revoked
    // between the check and the call), so the lint warning is suppressed.
    @SuppressLint("MissingPermission")
    override val locations: Flow<GeoPoint> = callbackFlow {
        if (!hasLocationPermission) {
            Log.i(TAG, "Location permission not granted; no location updates")
            close()
            return@callbackFlow
        }

        val callback = object : LocationCallback() {
            override fun onLocationResult(result: LocationResult) {
                val location = result.lastLocation ?: return
                offerFix(location.toGeoPoint())
            }
        }

        val request = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, updateIntervalMillis)
            .setMinUpdateIntervalMillis(minOf(MIN_UPDATE_INTERVAL_MILLIS, updateIntervalMillis))
            .setWaitForAccurateLocation(false)
            .build()

        try {
            fusedClient.lastLocation
                .addOnSuccessListener { location: Location? ->
                    if (location != null) offerFix(location.toGeoPoint())
                }
                .addOnFailureListener { e -> Log.w(TAG, "Last known location unavailable", e) }

            fusedClient.requestLocationUpdates(request, callback, Looper.getMainLooper())
                .addOnFailureListener { e ->
                    // e.g. Google Play services missing, or permission revoked asynchronously.
                    Log.w(TAG, "Location updates request failed", e)
                    close()
                }
        } catch (e: SecurityException) {
            Log.w(TAG, "Location permission revoked before requesting updates", e)
            close()
            return@callbackFlow
        }

        awaitClose { fusedClient.removeLocationUpdates(callback) }
    }

    override val isOnline: Flow<Boolean> = callbackFlow {
        val manager = connectivityManager
        if (manager == null) {
            trySend(false)
            close()
            return@callbackFlow
        }

        val callback = object : ConnectivityManager.NetworkCallback() {
            // Default-network callbacks arrive on a binder thread.
            @Volatile
            private var current: Network? = null

            override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
                current = network
                trySend(capabilities.hasValidatedInternet())
            }

            override fun onLost(network: Network) {
                // Ignore a late onLost for a network that has already been replaced as default.
                if (current == null || current == network) {
                    current = null
                    trySend(false)
                }
            }
        }

        trySend(manager.isCurrentlyOnline())
        try {
            manager.registerDefaultNetworkCallback(callback)
        } catch (e: RuntimeException) {
            // SecurityException, or TooManyRequestsException on some Android 11 builds.
            Log.w(TAG, "Cannot observe connectivity; keeping the initial status", e)
            close()
            return@callbackFlow
        }

        awaitClose {
            try {
                manager.unregisterNetworkCallback(callback)
            } catch (e: IllegalArgumentException) {
                Log.w(TAG, "Network callback was not registered", e)
            }
        }
    }.distinctUntilChanged()

    /**
     * Publishes [point] to [lastKnownLocation] unless it is older than the stored fix, and returns
     * whether it was accepted. Used for both the cached last location and live updates, which may
     * arrive in either order.
     */
    private fun acceptFix(point: GeoPoint): Boolean {
        while (true) {
            val previous = _lastKnownLocation.value
            if (previous != null && point.timeMillis < previous.timeMillis) return false
            if (_lastKnownLocation.compareAndSet(previous, point)) return true
        }
    }

    private fun ProducerScope<GeoPoint>.offerFix(point: GeoPoint) {
        if (acceptFix(point)) trySend(point)
    }

    private fun isGranted(permission: String): Boolean =
        ContextCompat.checkSelfPermission(appContext, permission) == PackageManager.PERMISSION_GRANTED

    private fun ConnectivityManager.isCurrentlyOnline(): Boolean = try {
        val network = activeNetwork
        network != null && getNetworkCapabilities(network)?.hasValidatedInternet() == true
    } catch (e: SecurityException) {
        Log.w(TAG, "ACCESS_NETWORK_STATE not granted", e)
        false
    }

    private fun NetworkCapabilities.hasValidatedInternet(): Boolean =
        hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)

    private fun Location.toGeoPoint(): GeoPoint = GeoPoint(
        latitude = latitude,
        longitude = longitude,
        accuracyMeters = if (hasAccuracy()) accuracy else null,
        timeMillis = time,
    )

    companion object {
        /** Upper bound required by Requirement 9.3. */
        const val MAX_INTERVAL_MILLIS = 2_000L
        const val DEFAULT_INTERVAL_MILLIS = 2_000L
        private const val MIN_UPDATE_INTERVAL_MILLIS = 1_000L
        private const val TAG = "LocationProvider"
    }
}
