package com.example.carimportsdemo.ui.home

import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel

class HomeViewModel : ViewModel() {

    private val _text = MutableLiveData<String>("This is home Fragment")
    val text: LiveData<String> = _text

    fun emitCarStatus(msg: String) {
        _text.postValue(msg)
    }
}
