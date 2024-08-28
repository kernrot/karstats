package de.kernrot.carstats.ui.details

import android.os.Handler
import android.os.Looper
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel
import de.kernrot.carstats.automotive.CarWrapper
import de.kernrot.carstats.automotive.GpsWrapper
import de.kernrot.carstats.automotive.SensorWrapper
import kotlin.reflect.KProperty
import kotlin.reflect.KProperty1
import kotlin.reflect.KProperty2
import kotlin.reflect.typeOf

class DetailsViewModel : ViewModel() {

    private val _text = MutableLiveData<String>().apply {
        value = "This is the DetailsFragment"
    }
    val text: LiveData<String> = _text



    private val updateDelay: Long = 1000
    private var updates: Int = 0

    init {
        val statsUpdateHandler = Handler(Looper.getMainLooper())
        statsUpdateHandler.post(object : Runnable {
            override fun run() {
                updates++;
                if(updates%10==0)
                {
                    _text.value =  arrayOf(
                        reflectInstanceToString(_car),
                        reflectInstanceToString(_sensors),
                        reflectInstanceToString(_car.getCar()),
                    ).joinToString("\n")
                }
                statsUpdateHandler.postDelayed(this, updateDelay)
            }


        })
    }

    private fun reflectInstanceToString(instance: Any) = arrayOf(
        ("[" + reflectInstanceName(instance) + "]: " + reflectInstancePropertiesCount(instance) + " Properties"),
        (reflectInstanceProperties(instance).joinToString("\n\t")),
    ).joinToString("\n\t+")

    private fun reflectInstancePropertiesCount(instance: Any): Int {
        val propertyMembers = instance::class.members
            .filterIsInstance<KProperty<*>>()

        return propertyMembers.size;
    }

    private fun reflectInstanceName(instance: Any): String {
        return instance::class.qualifiedName?:"[#]"
    }

    private fun reflectInstanceProperties (instance: Any): Array<String> {
        val propertyMembers = instance::class.members
            .filterIsInstance<KProperty<*>>()

        return propertyMembers.map {
            "\t" + reflectPropertyInfo(instance, it)
        }.toTypedArray()
    }

    private fun reflectPropertyInfo(instance: Any, property: KProperty<*> ) : String {

        var value : String = ""
        try {
            val getValue = property.getter.call(instance) ?: "null"
            val getClassType = getValue::class.toString()
            val getReturnType = property.returnType.toString()

            value = getValue.toString()

            try { // list cast
                val list = getValue as List<*>
                if (list.isNotEmpty()) {
                    value = "\t\t\t" + list.joinToString("\n\t\t\t")
                }
            } catch (_: Exception) {
                // not a list
            }

        } catch (e: Exception) {
            return "[" +property.name + "]: " + e::class.simpleName.toString()
        }

        return "["+property.name+"] : " + value + " (" + property.returnType.toString().split('.').last() + ")";
    }


    private lateinit var _car : CarWrapper
    fun emitCar(car: CarWrapper) {
        _car = car
    }

    private lateinit var _sensors : SensorWrapper
    fun emitSensors(sensors: SensorWrapper) {
        _sensors = sensors
    }
}