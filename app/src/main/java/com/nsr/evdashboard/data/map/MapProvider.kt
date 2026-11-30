package com.nsr.evdashboard.data.map

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Modifier

/**
 * A geographic position, independent of any map SDK so that UI code and fakes do not depend on
 * Google Maps types.
 *
 * @property accuracyMeters horizontal accuracy radius, or `null` when unknown.
 * @property timeMillis UTC time of the fix in milliseconds since the epoch (0 when unknown).
 */
@Immutable
data class GeoPoint(
    val latitude: Double,
    val longitude: Double,
    val accuracyMeters: Float? = null,
    val timeMillis: Long = 0L,
)

/**
 * Everything a [MapProvider] needs to render the mini map.
 *
 * @property location latest known phone position; the camera centers on it (Requirement 9.3).
 *   `null` before the first fix.
 * @property hasLocationPermission whether a location permission is granted. Implementations must
 *   not enable "my location" layers without it.
 * @property isOnline whether an internet connection is available. The mini map panel shows
 *   "Peta offline" when `false` (Requirement 9.5); the provider may still render cached tiles.
 * @property zoom camera zoom level used when centering on [location].
 */
@Immutable
data class MiniMapState(
    val location: GeoPoint? = null,
    val hasLocationPermission: Boolean = false,
    val isOnline: Boolean = true,
    val zoom: Float = DEFAULT_ZOOM,
) {
    companion object {
        const val DEFAULT_ZOOM = 16f
    }
}

/**
 * Abstraction over the map and navigation service (Requirement 9.7). The mini map panel talks to
 * maps only through this interface, so the implementation can be swapped (or faked in UI tests)
 * without changing the dashboard.
 */
interface MapProvider {

    /** Renders the map centered on [MiniMapState.location] (Requirement 9.3). */
    @Composable
    fun MiniMap(modifier: Modifier, state: MiniMapState)

    /**
     * Opens turn-by-turn directions to [destination] (free text such as an address or place name)
     * in an external navigation app (Requirement 9.6). Blank destinations are ignored. Never
     * throws when no app can handle the request.
     */
    fun openDirections(destination: String)
}
