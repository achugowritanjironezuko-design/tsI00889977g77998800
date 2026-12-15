package com.example.ui.navigation

import kotlinx.serialization.Serializable

@Serializable
sealed interface MeldRoute {
    @Serializable
    data object UsbDac : MeldRoute

    @Serializable
    data object Extensions : MeldRoute

    @Serializable
    data object EngineSettings : MeldRoute
}
