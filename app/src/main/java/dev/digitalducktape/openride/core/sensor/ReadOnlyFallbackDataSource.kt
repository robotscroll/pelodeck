package dev.digitalducktape.openride.core.sensor

import android.content.Context
import android.os.Build
import android.provider.Settings
import android.util.Log
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

/** Read-only fallback; never stops stock services or writes calibration/resistance. */
internal class ReadOnlyFallbackDataSource(
    private val context: Context,
    private val scope: CoroutineScope
) : BoundBikeDataSource {
    private val _metrics = MutableStateFlow(BikeMetrics.ZERO)
    override val metrics = _metrics.asStateFlow()
    private val _connectionState = MutableStateFlow<ConnectionState>(ConnectionState.Unavailable)
    override val connectionState = _connectionState.asStateFlow()
    @Volatile override var framesReceived: Long = 0
        private set
    private var job: Job? = null

    override fun start() {
        if (job?.isActive == true) return
        job = scope.launch(Dispatchers.IO) {
            var retry = 1000L
            while (isActive) {
                val links = mutableListOf<() -> BikeBoardLink>()
                val original = runCatching {
                    SensorDataLink.isOriginalBike(Build.MODEL) ||
                        Settings.Global.getString(context.contentResolver, "peloton_platform").equals("v1", true)
                }.getOrDefault(false)
                if (original) links.add { SensorDataLink(context) }
                links.add { WorkoutMetricsLink(context) }
                for (make in links) {
                    ensureActive()
                    var link: BikeBoardLink? = null
                    try {
                        val reader = make()
                        link = reader
                        runInterruptible { reader.open() }
                        while (isActive) {
                            val reading = runInterruptible { reader.read() }
                            ensureActive()
                            _metrics.value = reading
                            framesReceived++
                            _connectionState.value = ConnectionState.Connected
                            retry = 1000L
                            delay(200)
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Log.w("PeloDeckTelemetry", "Read-only path unavailable: ${link?.name}: ${e.javaClass.simpleName}")
                    } finally {
                        runCatching { link?.close() }
                        _connectionState.value = ConnectionState.Unavailable
                    }
                }
                delay(retry)
                retry = (retry * 2).coerceAtMost(8000)
            }
        }
    }

    override fun stop() {
        job?.cancel()
        job = null
        _connectionState.value = ConnectionState.Unavailable
    }
}
