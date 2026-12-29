/*
 *
 *  * Copyright (C) 2025 Artur Skowroński
 *  * This file is part of kNES, a fork of vNES (GPLv3) rewritten in Kotlin.
 *  *
 *  * vNES was originally developed by Brian F. R. (bfirsh) and released under the GPL-3.0 license.
 *  * This project is a reimplementation and extension of that work.
 *  *
 *  * kNES is licensed under the GNU General Public License v3.0.
 *  * See the LICENSE file for more details.
 *
 */

package knes.controllers

import knes.emulator.input.InputHandler
import com.badlogic.gdx.Gdx
import com.badlogic.gdx.Application
import com.badlogic.gdx.ApplicationListener
import com.badlogic.gdx.ApplicationLogger
import com.badlogic.gdx.Audio
import com.badlogic.gdx.Files
import com.badlogic.gdx.Graphics
import com.badlogic.gdx.Input
import com.badlogic.gdx.Net
import com.badlogic.gdx.Preferences
import com.badlogic.gdx.utils.Clipboard
import com.badlogic.gdx.LifecycleListener
import com.badlogic.gdx.backends.lwjgl3.Lwjgl3NativesLoader
import com.badlogic.gdx.controllers.Controllers
import com.badlogic.gdx.controllers.Controller
import com.badlogic.gdx.controllers.ControllerAdapter
import com.badlogic.gdx.utils.Array
import knes.controllers.helpers.JoyConInitializer
import knes.controllers.helpers.MacOsPermissionHelper
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.math.abs

/**
 * The gamepads attached to this machine.
 *
 * As a [ControllerProvider] it is the first of them, which is all a one-player interface
 * needs. As a [GamepadSource] it lists every one, for an interface that lets the user
 * choose who holds which.
 */
class GamepadController : ControllerProvider, GamepadSource {

    // Live: the library adds and removes entries as pads come and go.
    private var controllers: Array<Controller>? = null

    @Volatile
    private var known = Known(emptyList(), emptyList())

    private class Known(val attached: List<Controller>, val devices: List<Gamepad>)

    val statusMessage: String
        get() = devices().let { found ->
            if (found.isEmpty()) "No controllers found" else "Controllers: ${found.joinToString { it.id }}"
        }

    init {
        try {
            Lwjgl3NativesLoader.load()

            if (Gdx.app == null) {
                Gdx.app = GDXApplication()
            }
            controllers = Controllers.getControllers()
        } catch (e: Exception) {
            e.printStackTrace()
            controllers = null
        }
    }

    override fun devices(): List<Gamepad> {
        val attached = try {
            controllers?.let { live -> List(live.size) { live[it] } } ?: emptyList()
        } catch (_: IndexOutOfBoundsException) {
            // A pad was unplugged between the size and the read. The next call sees it gone.
            return known.devices
        }
        if (attached != known.attached) known = Known(attached, describe(attached))
        return known.devices
    }

    fun update() {
        // No update needed usually, it's event based or polling.
    }

    override fun getKeyState(padKey: Int): Short {
        try {
            return if (devices().firstOrNull()?.isPressed(padKey) == true) 0x41 else 0x40
        } catch (e: Exception) {
            e.printStackTrace()
            return 0x40
        }
    }

    override fun setKeyState(keyCode: Int, isPressed: Boolean) {
    }

    fun close() {
    }

    private fun describe(attached: List<Controller>): List<Gamepad> {
        val ids = uniqueNames(attached.map { it.name })
        val singles = attached.mapIndexed { i, controller -> single(controller, ids[i]) }
        val left = attached.indexOfFirst { it.name.contains("Joy-Con (L)", ignoreCase = true) }
        val right = attached.indexOfFirst { it.name.contains("Joy-Con (R)", ignoreCase = true) }
        if (left < 0 || right < 0) return singles
        // Both halves are also listed on their own, so two players can take one each.
        return listOf(joyConPair(attached[left], ids[left], attached[right], ids[right])) + singles
    }

    private fun joyConPair(left: Controller, leftId: String, right: Controller, rightId: String) =
        Gamepad(JOY_CON_PAIR, setOf(leftId, rightId)) { padKey ->
            when (padKey) {
                // Right Joy-Con for Actions
                // SDL GameController: A=0 (South), B=1 (East), X=2 (West), Y=3 (North).
                // Nintendo Layout: B is South, A is East.
                InputHandler.KEY_A -> right.getButton(1) // East (A)
                InputHandler.KEY_B -> right.getButton(0) // South (B)
                InputHandler.KEY_START -> right.getButton(9) // Plus -> Start or 9/10?

                // Left Joy-Con for Movement & Select
                InputHandler.KEY_SELECT -> left.getButton(8) // Minus -> Select (often 8)

                // D-Pad / Analog Stick
                // Stick is usually Axis 0 (X) and 1 (Y).
                InputHandler.KEY_UP -> left.getAxis(1) < -0.5f || left.getButton(2)
                InputHandler.KEY_DOWN -> left.getAxis(1) > 0.5f || left.getButton(1)
                InputHandler.KEY_LEFT -> left.getAxis(0) < -0.5f || left.getButton(0)
                InputHandler.KEY_RIGHT -> left.getAxis(0) > 0.5f || left.getButton(3)
                else -> false
            }
        }

    private fun single(controller: Controller, id: String): Gamepad =
        if (controller.name.contains("Joy-Con (L)", ignoreCase = true)) {
            // Joy-Con (L) Mapping (Sideways)
            // Stick: Axis 0 (Horizontal), Axis 1 (Vertical)
            // Buttons: 0=Left, 1=Down(B), 2=Up(X), 3=Right(A)
            // Minus: 8 or 9
            Gamepad(id) { padKey ->
                when (padKey) {
                    InputHandler.KEY_A -> controller.getButton(3) // Right Arrow -> A
                    InputHandler.KEY_B -> controller.getButton(1) // Down Arrow -> B
                    InputHandler.KEY_START -> controller.getButton(9) // Minus -> Start
                    InputHandler.KEY_SELECT -> controller.getButton(8) // Capture -> Select

                    InputHandler.KEY_UP -> controller.getAxis(1) < -0.5f
                    InputHandler.KEY_DOWN -> controller.getAxis(1) > 0.5f
                    InputHandler.KEY_LEFT -> controller.getAxis(0) < -0.5f
                    InputHandler.KEY_RIGHT -> controller.getAxis(0) > 0.5f
                    else -> false
                }
            }
        } else {
            // Standard Controller Mapping (Xbox-like)
            Gamepad(id) { padKey ->
                val mapping = controller.mapping
                when (padKey) {
                    InputHandler.KEY_A -> controller.getButton(mapping.buttonB)
                    InputHandler.KEY_B -> controller.getButton(mapping.buttonY)
                    InputHandler.KEY_START -> controller.getButton(mapping.buttonStart)
                    InputHandler.KEY_SELECT -> controller.getButton(mapping.buttonBack)
                    InputHandler.KEY_UP -> controller.getButton(mapping.buttonDpadUp) || controller.getAxis(mapping.axisLeftY) < -0.5f
                    InputHandler.KEY_DOWN -> controller.getButton(mapping.buttonDpadDown) || controller.getAxis(mapping.axisLeftY) > 0.5f
                    InputHandler.KEY_LEFT -> controller.getButton(mapping.buttonDpadLeft) || controller.getAxis(mapping.axisLeftX) < -0.5f
                    InputHandler.KEY_RIGHT -> controller.getButton(mapping.buttonDpadRight) || controller.getAxis(mapping.axisLeftX) > 0.5f
                    else -> false
                }
            }
        }

    companion object {
        const val JOY_CON_PAIR = "Joy-Con (L) + (R)"
    }
}

class GDXApplication : Application {
    private val executor = Executors.newSingleThreadScheduledExecutor()
    private var postRunnableCount = 0

    init {
        println("GDXApplication Initialized")
    }

    override fun getApplicationListener(): ApplicationListener? = null
    override fun getGraphics(): Graphics? = null
    override fun getAudio(): Audio? = null
    override fun getInput(): Input? = null
    override fun getFiles(): Files? = null
    override fun getNet(): Net? = null
    override fun log(tag: String?, message: String?) {}
    override fun log(tag: String?, message: String?, exception: Throwable?) {}
    override fun error(tag: String?, message: String?) {}
    override fun error(tag: String?, message: String?, exception: Throwable?) {}
    override fun debug(tag: String?, message: String?) {}
    override fun debug(tag: String?, message: String?, exception: Throwable?) {}
    override fun setLogLevel(logLevel: Int) {}
    override fun getLogLevel(): Int = 0
    override fun getType(): Application.ApplicationType = Application.ApplicationType.Desktop
    override fun getVersion(): Int = 0
    override fun getJavaHeap(): Long = 0
    override fun getNativeHeap(): Long = 0
    override fun getPreferences(name: String?): Preferences? = null
    override fun getClipboard(): Clipboard? = null

    override fun postRunnable(runnable: Runnable?) {
        postRunnableCount++
        runnable?.let {
            executor.schedule(it, 16, TimeUnit.MILLISECONDS)
        }
    }

    override fun exit() {
        executor.shutdown()
    }

    override fun addLifecycleListener(listener: LifecycleListener?) {}
    override fun removeLifecycleListener(listener: LifecycleListener?) {}
    override fun setApplicationLogger(p0: ApplicationLogger?) {}
    override fun getApplicationLogger(): ApplicationLogger? = null
}

fun main() {
    // 1. macOS Permissions
    println("--- Checking macOS Permissions ---")
    val hasPermission = MacOsPermissionHelper.checkAndRequestInputMonitoring()
    if (!hasPermission) {
        println("WARNING: Input Monitoring permission missing or denied. Joy-Cons may not work.")
    }

    // 2. Joy-Con Handshake
    println("--- Initializing Joy-Cons (HID Handshake) ---")
    try {
        JoyConInitializer.initializeJoyCons()
    } catch (e: Throwable) {
        println("Failed to initialize Joy-Cons via HID: ${e.message}")
        e.printStackTrace()
    }

    val gamepadController = GamepadController()
    println("--- DIAGNOSTIC MODE ---")
    println(gamepadController.statusMessage)
    println("Press buttons and move sticks on ANY controller to identify IDs...")

    val controllers = Controllers.getControllers()
    if (controllers.size == 0) return

    for (controller in controllers) {
        println("Controller Found: '${controller.name}'")
        println("  Buttons: ${controller.minButtonIndex} to ${controller.maxButtonIndex}")
    }
    
    // Add global listener to catch events
    Controllers.addListener(object : ControllerAdapter() {
        override fun connected(controller: Controller) {
            println("Connected: ${controller.name}")
        }

        override fun disconnected(controller: Controller) {
            println("Disconnected: ${controller.name}")
        }

        override fun buttonDown(controller: Controller, buttonCode: Int): Boolean {
            println("[LISTENER] ${controller.name} Button DOWN: $buttonCode")
            return false
        }

        override fun buttonUp(controller: Controller, buttonCode: Int): Boolean {
            println("[LISTENER] ${controller.name} Button UP: $buttonCode")
            return false
        }

        override fun axisMoved(controller: Controller, axisCode: Int, value: Float): Boolean {
            if (abs(value) > 0.2) {
                println("[LISTENER] ${controller.name} Axis $axisCode: $value")
            }
            return false
        }
    })

    while (true) {
        gamepadController.update()

        // Also poll just in case listener doesn't work (which would be weird, but for completeness)
        for (controller in controllers) {
             // Scan Axes (polling)
            for (i in 0..10) {
                 try {
                     val axisVal = controller.getAxis(i)
                     if (abs(axisVal) > 0.2) {
                         // println("[POLL] ${controller.name} Axis $i: $axisVal") 
                     }
                 } catch (_: Exception) { }
            }
        }

        try {
            Thread.sleep(50)
        } catch (_: InterruptedException) {
            break
        }
    }
    gamepadController.close()
}
