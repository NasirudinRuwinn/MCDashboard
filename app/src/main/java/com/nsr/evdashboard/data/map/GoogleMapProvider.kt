package com.nsr.evdashboard.data.map

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import com.google.android.gms.maps.model.CameraPosition
import com.google.android.gms.maps.model.LatLng
import com.google.maps.android.compose.GoogleMap
import com.google.maps.android.compose.MapProperties
import com.google.maps.android.compose.MapUiSettings
import com.google.maps.android.compose.rememberCameraPositionState

/**
 * [MapProvider] backed by Google Maps (`maps-compose`).
 *
 * The API key is read by the Maps SDK from the `com.google.android.geo.API_KEY` manifest
 * meta-data, which the Secrets Gradle Plugin fills from `secrets.properties` (Requirement 9.8).
 *
 * Directions open in the Google Maps app through a `google.navigation:` intent, falling back to a
 * Maps URL (browser or any Maps-capable app) when the app is not installed.
 *
 * @param context any context; only the application context is kept, so intents are started with
 *   [Intent.FLAG_ACTIVITY_NEW_TASK].
 */
class GoogleMapProvider(context: Context) : MapProvider {

    private val appContext: Context = context.applicationContext

    @Composable
    override fun MiniMap(modifier: Modifier, state: MiniMapState) {
        val cameraPositionState = rememberCameraPositionState {
            position = CameraPosition.fromLatLngZoom(
                state.location?.toLatLng() ?: DEFAULT_CENTER,
                if (state.location != null) state.zoom else DEFAULT_OVERVIEW_ZOOM,
            )
        }

        // Re-center on each new fix. CameraPosition does not need MapsInitializer, unlike
        // CameraUpdateFactory, so this is safe before the map is attached. The camera is left alone
        // while the user is dragging or zooming.
        val location = state.location
        LaunchedEffect(location?.latitude, location?.longitude) {
            if (location != null && !cameraPositionState.isMoving) {
                val current = cameraPositionState.position
                val zoom = if (current.zoom < MIN_FOLLOW_ZOOM) state.zoom else current.zoom
                cameraPositionState.position = CameraPosition.Builder(current)
                    .target(location.toLatLng())
                    .zoom(zoom)
                    .build()
            }
        }

        // Enabling the my-location layer without permission throws SecurityException.
        val properties = remember(state.hasLocationPermission) {
            MapProperties(isMyLocationEnabled = state.hasLocationPermission)
        }
        val uiSettings = remember {
            MapUiSettings(
                compassEnabled = false,
                mapToolbarEnabled = false,
                myLocationButtonEnabled = false,
                zoomControlsEnabled = false,
                indoorLevelPickerEnabled = false,
            )
        }

        GoogleMap(
            modifier = modifier,
            cameraPositionState = cameraPositionState,
            properties = properties,
            uiSettings = uiSettings,
        )
    }

    override fun openDirections(destination: String) {
        val trimmed = destination.trim()
        if (trimmed.isEmpty()) return
        val encoded = Uri.encode(trimmed)

        val candidates = listOf(
            // Turn-by-turn navigation in the Google Maps app.
            Intent(Intent.ACTION_VIEW, Uri.parse("google.navigation:q=$encoded"))
                .setPackage(GOOGLE_MAPS_PACKAGE),
            // Universal Maps URL: opens the Maps app if present, otherwise the browser.
            Intent(
                Intent.ACTION_VIEW,
                Uri.parse("https://www.google.com/maps/dir/?api=1&destination=$encoded"),
            ),
        )

        for (intent in candidates) {
            try {
                appContext.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                return
            } catch (e: ActivityNotFoundException) {
                Log.w(TAG, "No activity for ${intent.data?.scheme} directions intent", e)
            } catch (e: SecurityException) {
                Log.w(TAG, "Directions intent rejected", e)
            }
        }
        Log.w(TAG, "No app available to open directions")
    }

    private fun GeoPoint.toLatLng(): LatLng = LatLng(latitude, longitude)

    private companion object {
        const val TAG = "GoogleMapProvider"
        const val GOOGLE_MAPS_PACKAGE = "com.google.android.apps.maps"

        /** Overview of Indonesia, shown before the first location fix. */
        val DEFAULT_CENTER = LatLng(-2.5, 118.0)
        const val DEFAULT_OVERVIEW_ZOOM = 4f

        /** Below this zoom (e.g. still at the overview), following a fix jumps to the street zoom. */
        const val MIN_FOLLOW_ZOOM = 10f
    }
}
