package labs.cerberus.plugins.afk.listener

import labs.cerberus.plugins.afk.AfkManager
import labs.cerberus.ts.event.EventHandler
import labs.cerberus.ts.event.Listener
import labs.cerberus.ts.event.ServerConnectedEvent
import labs.cerberus.ts.event.ServerDisconnectedEvent

class ConnectionListener(private val manager: AfkManager) : Listener {
    @EventHandler fun onConnected(event: ServerConnectedEvent) { manager.connectionChanged() }
    @EventHandler fun onDisconnected(event: ServerDisconnectedEvent) { manager.connectionChanged() }
}
