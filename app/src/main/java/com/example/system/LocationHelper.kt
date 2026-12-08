package com.example.system

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Geocoder
import android.location.Location
import android.os.Build
import androidx.core.content.ContextCompat
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.CancellationTokenSource
import com.google.android.gms.tasks.Task
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale
import kotlin.coroutines.resume

data class CapturedLocation(
    val latitude: Double?,
    val longitude: Double?,
    val addressLabel: String
)

object LocationHelper {

    fun hasLocationPermission(context: Context): Boolean {
        val fine = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        val coarse = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        return fine || coarse
    }

    @SuppressLint("MissingPermission")
    suspend fun captureCurrentLocation(context: Context): CapturedLocation {
        if (!hasLocationPermission(context)) {
            return CapturedLocation(
                latitude = null,
                longitude = null,
                addressLabel = "Localização não autorizada"
            )
        }

        val fusedClient = LocationServices.getFusedLocationProviderClient(context)
        val location: Location? = withTimeoutOrNull(6500L) {
            try {
                val cts = CancellationTokenSource()
                val current = fusedClient.getCurrentLocation(
                    Priority.PRIORITY_BALANCED_POWER_ACCURACY,
                    cts.token
                ).awaitOrNull()
                current ?: fusedClient.lastLocation.awaitOrNull()
            } catch (_: Exception) {
                try {
                    fusedClient.lastLocation.awaitOrNull()
                } catch (_: Exception) {
                    null
                }
            }
        }

        if (location == null) {
            return CapturedLocation(
                latitude = null,
                longitude = null,
                addressLabel = "GPS indisponível no momento (modo offline)"
            )
        }

        val address = resolveAddress(context, location.latitude, location.longitude)
            ?: String.format(
                Locale.US,
                "GPS: %.5f, %.5f",
                location.latitude,
                location.longitude
            )

        return CapturedLocation(
            latitude = location.latitude,
            longitude = location.longitude,
            addressLabel = address.take(200)
        )
    }

    private suspend fun resolveAddress(
        context: Context,
        latitude: Double,
        longitude: Double
    ): String? = withContext(Dispatchers.IO) {
        if (!Geocoder.isPresent()) return@withContext null
        try {
            val geocoder = Geocoder(context, Locale("pt", "BR"))
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                withTimeoutOrNull(2500L) {
                    suspendCancellableCoroutine { cont ->
                        geocoder.getFromLocation(latitude, longitude, 1) { list ->
                            val first = list.firstOrNull()
                            val formatted = first?.let { formatAddress(it) }
                            if (cont.isActive) cont.resume(formatted)
                        }
                    }
                }
            } else {
                @Suppress("DEPRECATION")
                val list = geocoder.getFromLocation(latitude, longitude, 1)
                list?.firstOrNull()?.let { formatAddress(it) }
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun formatAddress(addr: android.location.Address): String {
        val parts = listOfNotNull(
            addr.thoroughfare?.takeIf { it.isNotBlank() },
            addr.subThoroughfare?.takeIf { it.isNotBlank() },
            addr.subLocality?.takeIf { it.isNotBlank() },
            addr.locality?.takeIf { it.isNotBlank() } ?: addr.subAdminArea?.takeIf { it.isNotBlank() },
            addr.adminArea?.takeIf { it.isNotBlank() }
        )
        return if (parts.isNotEmpty()) {
            parts.joinToString(", ")
        } else {
            addr.getAddressLine(0) ?: ""
        }
    }

    private suspend fun <T> Task<T>.awaitOrNull(): T? = suspendCancellableCoroutine { cont ->
        addOnCompleteListener { task ->
            if (cont.isActive) {
                cont.resume(if (task.isSuccessful) task.result else null)
            }
        }
    }
}
