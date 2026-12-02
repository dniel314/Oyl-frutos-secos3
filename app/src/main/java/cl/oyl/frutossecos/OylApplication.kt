package cl.oyl.frutossecos

import android.app.Application
import cl.oyl.frutossecos.core.di.ApplicationScope
import cl.oyl.frutossecos.data.local.seed.DatabaseSeeder
import cl.oyl.frutossecos.data.sync.BackendSync
import dagger.hilt.android.HiltAndroidApp
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.osmdroid.config.Configuration

@HiltAndroidApp
class OylApplication : Application() {
    @Inject lateinit var seeder: DatabaseSeeder
    @Inject lateinit var sync: BackendSync
    @Inject @ApplicationScope lateinit var appScope: CoroutineScope

    override fun onCreate() {
        super.onCreate()
        // osmdroid exige un User-Agent propio para usar los tiles de OpenStreetMap.
        Configuration.getInstance().userAgentValue = packageName
        appScope.launch {
            // 1) Caché local mínima para que la app abra al instante aunque no haya red.
            seeder.seedIfNeeded()
            // 2) Con backend: sincroniza al iniciar, al iniciar/cerrar sesión y periódicamente.
            if (BuildConfig.USE_REMOTE_REPOSITORIES && !isJvmTest()) sync.start(appScope)
        }
    }

    /** Las pruebas Robolectric no tienen servidor: no se programan sincronizaciones. */
    private fun isJvmTest(): Boolean = System.getProperty("oyl.useRemote") == "false"
}
