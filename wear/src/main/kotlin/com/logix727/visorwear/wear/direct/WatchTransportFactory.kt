// Adapted from Visor's AndroidTransportFactory (https://github.com/macedonga/visor, AGPL-3.0).
package com.logix727.visorwear.wear.direct

import android.content.Context
import com.macedonga.visor.core.connection.GlassesLink
import com.macedonga.visor.core.connection.TransportFactory
import com.macedonga.visor.core.transport.BluetoothLeTransport
import com.macedonga.visor.core.transport.BluetoothRfcommTransport
import com.macedonga.visor.core.transport.LeFirstTransport
import com.macedonga.visor.core.transport.LeKeeper
import com.macedonga.visor.core.transport.TcpTransport
import com.macedonga.visor.core.transport.Transport

/** The watch's byte pipe to the glasses: LE first (survives their sleep), RFCOMM while there is no LE link. */
internal class WatchTransportFactory(private val context: Context, private val keeper: LeKeeper) : TransportFactory {
    override fun create(link: GlassesLink): Transport = when (link) {
        is GlassesLink.Bluetooth -> LeFirstTransport(
            le = BluetoothLeTransport(context, link.address, null, keeper),
            rfcomm = BluetoothRfcommTransport(context = context, address = link.address, wireLog = null),
            keeper = keeper,
            onLe = {},
        )
        is GlassesLink.Wifi -> TcpTransport(link.host, link.port, null, link.sockets)
    }
}
