package de.kernrot.carstats

import android.annotation.SuppressLint
import android.content.Context
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.location.LocationManager
import android.os.Bundle
import android.view.Menu
import android.widget.TextView
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.drawerlayout.widget.DrawerLayout
import androidx.navigation.findNavController
import androidx.navigation.ui.AppBarConfiguration
import androidx.navigation.ui.navigateUp
import androidx.navigation.ui.setupActionBarWithNavController
import androidx.navigation.ui.setupWithNavController
import com.google.android.material.navigation.NavigationView
import com.google.android.material.snackbar.BaseTransientBottomBar
import com.google.android.material.snackbar.Snackbar
import de.kernrot.carstats.automotive.CarWrapper
import de.kernrot.carstats.automotive.GpsWrapper
import de.kernrot.carstats.automotive.SensorWrapper
import de.kernrot.carstats.databinding.ActivityMainBinding
import de.kernrot.carstats.ui.stats.StatsViewModel
import java.util.Date
import java.util.UUID

class MainActivity : AppCompatActivity() {
    private lateinit var appBarConfiguration: AppBarConfiguration
    private lateinit var binding: ActivityMainBinding

    private lateinit var preference : SharedPreferences

    private val statsViewModel: StatsViewModel by viewModels()

    private val permissionsDict: MutableMap<Int, String> = mutableMapOf()

    @SuppressLint("MissingPermission")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        requestAllPermissions()

        preference = applicationContext.getSharedPreferences("CarStats", Context.MODE_PRIVATE)
        val uuid = preference.getString("uuid", "")
        if(uuid == "")
        {
            val e = preference.edit()
            e.putString("uuid", UUID.randomUUID().toString())
            e.apply()
            e.commit()
        }

        statsViewModel.emitCar(CarWrapper(applicationContext))
        statsViewModel.emitSensors(SensorWrapper(applicationContext))

        val gpsLocation = GpsWrapper()
        val locationManager = getSystemService(LOCATION_SERVICE) as LocationManager
        locationManager.requestLocationUpdates(LocationManager.GPS_PROVIDER, 500, 1.0f, gpsLocation)
        statsViewModel.emitGps(gpsLocation)

        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        setSupportActionBar(binding.appBarMain.toolbar)

        binding.appBarMain.fab.setOnClickListener { view ->
            run {
                val permissionsText =
                permissionsDict.entries.joinToString("\n") {
                        (key, value) ->
                    "Car $key: " + value.replace("requires android.car.","")
                }

                Snackbar.make(
                    view,
                    "requestAllPermissions\n$permissionsText",
                    BaseTransientBottomBar.LENGTH_INDEFINITE)
                    .apply {
                        this.view.findViewById<TextView>(com.google.android.material.R.id.snackbar_text)?.apply {
                            maxLines = 5
                            isSingleLine = false
                        }
                    }.show()

                requestAllPermissions()
            }
        }
        val drawerLayout: DrawerLayout = binding.drawerLayout
        val navView: NavigationView = binding.navView
        val navController = findNavController(R.id.nav_host_fragment_content_main)
        // Passing each menu ID as a set of Ids because each
        // menu should be considered as top level destinations.
        appBarConfiguration = AppBarConfiguration(
            setOf(
                R.id.nav_home, R.id.nav_gallery, R.id.nav_slideshow
            ), drawerLayout
        )
        setupActionBarWithNavController(navController, appBarConfiguration)
        navView.setupWithNavController(navController)
    }

    private fun requestAllPermissions() {
        val permissions = getAllManifestPermissions()

        val permissionsToRequest = permissions.filter {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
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

        for ((index, result) in grantResults.withIndex()) {
            if (result == PackageManager.PERMISSION_GRANTED) {
                // okay
            } else {
                permissionsDict[index] = permissions[index]
            }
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

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        // Inflate the menu; this adds items to the action bar if it is present.
        menuInflater.inflate(R.menu.main, menu)
        return true
    }

    override fun onSupportNavigateUp(): Boolean {
        val navController = findNavController(R.id.nav_host_fragment_content_main)
        return navController.navigateUp(appBarConfiguration) || super.onSupportNavigateUp()
    }
}