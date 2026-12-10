package com.logix727.visorwear.phone

import com.logix727.visorwear.shared.PairInfo
import kotlinx.coroutines.flow.MutableStateFlow

/** Live session state shared between the monitor service, bridge service, UI and snapshot publisher. */
internal object PhoneRuntimeState {
    val liveAiActive = MutableStateFlow(false)
    val glassesLightOn = MutableStateFlow(false)
    val viewfinderActive = MutableStateFlow(false)
    val pairs = MutableStateFlow<List<PairInfo>>(emptyList())
    val lastEvent = MutableStateFlow("")
}
