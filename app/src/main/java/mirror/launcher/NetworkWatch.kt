package mirror.launcher

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.util.Log
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import java.util.concurrent.ConcurrentHashMap

/** The networks that are there now, as [rememberNetworkVersion] hears of them. */
val networksUp: MutableSet<Network> = ConcurrentHashMap.newKeySet()

/**
 * Counts network arrivals so fetch loops can restart the moment Wi-Fi comes
 * back, instead of waiting out a retry timer. After a drop this process was
 * seen failing name resolution for minutes while the shell resolved fine.
 */
@Composable
fun rememberNetworkVersion(): State<Int> {
    val context = LocalContext.current
    val version = remember { mutableIntStateOf(0) }
    DisposableEffect(context) {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                Log.i("Mirror", "network available")
                networksUp.add(network)
                version.intValue++
            }

            override fun onLost(network: Network) {
                networksUp.remove(network)
            }
        }
        val request = NetworkRequest.Builder().addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET).build()
        cm.registerNetworkCallback(request, callback)
        onDispose { cm.unregisterNetworkCallback(callback) }
    }
    return version
}
