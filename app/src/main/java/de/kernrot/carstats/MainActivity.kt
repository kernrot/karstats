package de.kernrot.carstats

import android.annotation.SuppressLint
import android.content.Context
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.content.pm.PermissionInfo
import android.content.res.ColorStateList
import android.os.Bundle
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.navigation.NavController
import androidx.navigation.NavOptions
import androidx.navigation.fragment.NavHostFragment
import de.kernrot.carstats.automotive.CarWrapper
import de.kernrot.carstats.automotive.GpsWrapper
import de.kernrot.carstats.automotive.SensorWrapper
import de.kernrot.carstats.databinding.ActivityMainBinding
import de.kernrot.carstats.ui.car.CarViewModel
import de.kernrot.carstats.ui.details.DetailsViewModel
import de.kernrot.carstats.ui.log.LogViewModel
import de.kernrot.carstats.ui.stats.StatsViewModel
import java.util.UUID

class MainActivity : AppCompatActivity() {
    private lateinit var binding: ActivityMainBinding

    private lateinit var preference: SharedPreferences

    private val statsViewModel: StatsViewModel by viewModels()
    private val carViewModel: CarViewModel by viewModels()
    private val detailsViewModel: DetailsViewModel by viewModels()
    private val logViewModel: LogViewModel by viewModels()

    private val permissionsDict: MutableMap<Int, String> = mutableMapOf()

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(AppPreferences.applyScaling(newBase))
    }

    @SuppressLint("MissingPermission")
    override fun onCreate(savedInstanceState: Bundle?) {
        AppPreferences.applyThemeMode(this)
        super.onCreate(savedInstanceState)

        requestAllPermissions()

        // init settings
        preference = applicationContext.getSharedPreferences("CarStats", Context.MODE_PRIVATE)
        val uuid = preference.getString("uuid", "")
        if (uuid == "") {
            val e = preference.edit()
            e.putString("uuid", UUID.randomUUID().toString())
            e.apply()
            e.commit()
        }

        // create data wrappers
        val car = CarWrapper(applicationContext)
        val sensors = SensorWrapper(applicationContext)
        val gps = GpsWrapper(applicationContext)

        // init statsViewModel
        statsViewModel.emitCar(car)
        statsViewModel.emitSensors(sensors)
        statsViewModel.emitGps(gps)
        statsViewModel.emitEndpointUrlProvider { AppPreferences.getEndpointUrl(applicationContext) }

        // init carViewModel
        carViewModel.emitCar(car)
        carViewModel.emitGps(gps)
        carViewModel.emitSensors(sensors)

        // init detailsViewModel
        detailsViewModel.initPreferences(applicationContext)
        detailsViewModel.emitSensors(sensors)
        detailsViewModel.emitCar(car)
        detailsViewModel.emitGps(gps)

        // init logViewModel
        logViewModel.init(applicationContext, car, sensors, gps)

        // init bindings
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        val navHostFragment = supportFragmentManager
            .findFragmentById(R.id.nav_host_fragment_content_main) as NavHostFragment
        val navController = navHostFragment.navController
        setupBottomBar(navController)
    }

    private fun setupBottomBar(navController: NavController) {
        val navItems = listOf(
            Triple(R.id.nav_car, binding.navBtnCar, Pair(binding.navIconCar, binding.navLabelCar)),
            Triple(R.id.nav_gallery, binding.navBtnDetails, Pair(binding.navIconDetails, binding.navLabelDetails)),
            Triple(R.id.nav_log, binding.navBtnLog, Pair(binding.navIconLog, binding.navLabelLog)),
            Triple(R.id.nav_camera, binding.navBtnCamera, Pair(binding.navIconCamera, binding.navLabelCamera)),
            Triple(R.id.nav_slideshow, binding.navBtnSettings, Pair(binding.navIconSettings, binding.navLabelSettings)),
        )

        val navOptions = NavOptions.Builder()
            .setLaunchSingleTop(true)
            .setRestoreState(true)
            .setPopUpTo(navController.graph.startDestinationId, inclusive = false, saveState = true)
            .build()

        for ((destId, container, _) in navItems) {
            container.setOnClickListener {
                if (navController.currentDestination?.id != destId) {
                    navController.navigate(destId, null, navOptions)
                }
            }
        }

        val activeColor = ContextCompat.getColor(this, R.color.accent_primary)
        val inactiveColor = ContextCompat.getColor(this, R.color.text_secondary)

        navController.addOnDestinationChangedListener { _, destination, _ ->
            for ((destId, _, iconAndLabel) in navItems) {
                val color = if (destination.id == destId) activeColor else inactiveColor
                iconAndLabel.first.imageTintList = ColorStateList.valueOf(color)
                iconAndLabel.second.setTextColor(color)
            }
        }
    }

    private fun requestAllPermissions() {
        val permissions = getAllManifestPermissions()

        val permissionsToRequest = permissions.filter { perm ->
            if (ContextCompat.checkSelfPermission(this, perm) == PackageManager.PERMISSION_GRANTED) {
                return@filter false
            }
            try {
                val info = packageManager.getPermissionInfo(perm, 0)
                info.protection == PermissionInfo.PROTECTION_DANGEROUS
            } catch (_: PackageManager.NameNotFoundException) {
                // Keep android.car permissions in case OEM defines them as runtime
                perm.startsWith("android.car.permission.")
            }
        }

        if (permissionsToRequest.isNotEmpty()) {
            ActivityCompat.requestPermissions(this, permissionsToRequest.toTypedArray(), 0)
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray,
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)

        var anyGranted = false
        for ((index, result) in grantResults.withIndex()) {
            if (result == PackageManager.PERMISSION_GRANTED) {
                anyGranted = true
            } else {
                permissionsDict[index] = permissions[index]
            }
        }

        if (anyGranted) {
            carViewModel.refreshAfterPermissions()
            detailsViewModel.refreshAfterPermissions()
            logViewModel.refreshSensors()
        }
    }

    private fun getAllManifestPermissions(): Array<String> {
        return try {
            val packageInfo = packageManager.getPackageInfo(
                packageName,
                PackageManager.GET_PERMISSIONS
            )
            packageInfo.requestedPermissions ?: emptyArray()
        } catch (e: PackageManager.NameNotFoundException) {
            e.printStackTrace()
            emptyArray()
        }
    }
}
