package com.trove.feature.cleaner

import com.trove.feature.cleaner.appcontrol.AppAction
import com.trove.feature.cleaner.appcontrol.AppControlRules
import com.trove.feature.cleaner.appcontrol.AppRow
import com.trove.feature.cleaner.appcontrol.AppSort
import com.trove.feature.cleaner.appcontrol.DeviceUser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppControlRulesTest {

    private fun row(pkg: String, label: String = pkg, system: Boolean = false, enabled: Boolean = true,
                    size: Long = 0, inst: Long = 0, upd: Long = 0) =
        AppRow(pkg, label, "1.0", 1, system, enabled, inst, upd, size)

    // ---- protection ----------------------------------------------------------

    @Test
    fun `critical system packages are protected, ordinary apps are not`() {
        for (p in listOf("android", "com.android.systemui", "com.android.settings", "com.android.phone",
            "com.android.providers.media.module", "com.google.android.gms", "com.android.networkstack.tethering",
            "com.android.inputmethod.latin", "com.android.vending")) {
            assertTrue(p, AppControlRules.isProtected(p))
        }
        for (p in listOf("com.whatsapp", "org.mozilla.firefox", "com.example.androidtool", "com.google.android.youtube")) {
            assertFalse(p, AppControlRules.isProtected(p))
        }
    }

    @Test
    fun `device-specific protection covers launcher keyboard and Trove itself`() {
        val dyn = setOf("com.fam.trove", "com.mylauncher", "com.mykeyboard")
        assertTrue(AppControlRules.isProtected("com.mylauncher", dyn))
        assertFalse(AppControlRules.isProtected("com.mylauncher"))
        assertNull(AppControlRules.rootCommand(AppAction.DISABLE, "com.fam.trove", 0, dyn))
    }

    @Test
    fun `protected packages never get a command for any action`() {
        for (a in AppAction.values()) {
            assertNull(a.name, AppControlRules.rootCommand(a, "com.android.systemui", 0))
            assertNull(a.name, AppControlRules.rootCommand(a, "android", 0))
        }
    }

    // ---- commands ------------------------------------------------------------

    @Test
    fun `commands are exact`() {
        assertEquals("pm disable-user --user 0 \"com.x.y\"", AppControlRules.rootCommand(AppAction.DISABLE, "com.x.y", 0))
        assertEquals("pm enable --user 10 \"com.x.y\"", AppControlRules.rootCommand(AppAction.ENABLE, "com.x.y", 10))
        assertEquals("am force-stop --user 0 \"com.x.y\"", AppControlRules.rootCommand(AppAction.FORCE_STOP, "com.x.y", 0))
        assertEquals("pm uninstall --user 0 \"com.x.y\"", AppControlRules.rootCommand(AppAction.UNINSTALL_FOR_USER, "com.x.y", 0))
        assertEquals("cmd package install-existing --user 0 \"com.x.y\"", AppControlRules.rootCommand(AppAction.RESTORE_FOR_USER, "com.x.y", 0))
    }

    @Test
    fun `hostile names and bad users never reach the shell`() {
        for (bad in listOf("", "a b", "a;reboot", "a\"; rm -rf /; \"", "\$(id)", "a`id`", "../x", ".hidden", "a\nb")) {
            assertNull(bad, AppControlRules.rootCommand(AppAction.UNINSTALL_FOR_USER, bad, 0))
        }
        assertNull(AppControlRules.rootCommand(AppAction.DISABLE, "com.x.y", -1))
        assertNull(AppControlRules.rootCommand(AppAction.DISABLE, "com.x.y", 1000))
        assertNotNull(AppControlRules.rootCommand(AppAction.DISABLE, "com.x.y", 999))
    }

    @Test
    fun `success is judged from the text because pm can exit 0 on failure`() {
        assertTrue(AppControlRules.succeeded(0, "Success\n"))
        assertTrue(AppControlRules.succeeded(0, "Package com.x new state: disabled-user\n"))
        assertFalse(AppControlRules.succeeded(0, "Failure [DELETE_FAILED_DEVICE_POLICY_MANAGER]"))
        assertFalse(AppControlRules.succeeded(0, "Error: java.lang.IllegalArgumentException"))
        assertFalse(AppControlRules.succeeded(0, "Unknown option --foo"))
        assertFalse(AppControlRules.succeeded(1, "Success"))
    }

    // ---- parsing -------------------------------------------------------------

    @Test
    fun `users and packages parse, junk is dropped`() {
        val users = AppControlRules.parseUsers(
            "Users:\n\tUserInfo{0:Owner:c13} running\n\tUserInfo{10:Work profile:1030} running\n\tUserInfo{10:Dup:1030}\n\tUserInfo{x:bad:1}\n"
        )
        assertEquals(listOf(DeviceUser(0, "Owner"), DeviceUser(10, "Work profile")), users)
        val pkgs = AppControlRules.parsePackages("package:com.a.b\n package:org.c \npackage:bad name\nnoise\npackage:x;y\npackage:com.d.e installer=1\n")
        assertEquals(setOf("com.a.b", "org.c", "com.d.e"), pkgs)
    }

    // ---- filter and sort -----------------------------------------------------

    @Test
    fun `filter by query, kind and disabled state`() {
        val rows = listOf(
            row("com.alpha", "Alpha"), row("com.beta", "Beta", system = true),
            row("com.gamma", "Gamma", enabled = false), row("org.delta.alpha", "Delta", system = true, enabled = false)
        )
        assertEquals(listOf("Alpha", "Gamma"), AppControlRules.filter(rows, "", true, false, false).map { it.label })
        assertEquals(listOf("Beta", "Delta"), AppControlRules.filter(rows, "", false, true, false).map { it.label })
        assertEquals(listOf("Alpha", "Delta"), AppControlRules.filter(rows, "ALPHA", true, true, false).map { it.label })
        assertEquals(listOf("Gamma", "Delta"), AppControlRules.filter(rows, "", true, true, true).map { it.label })
        assertTrue(AppControlRules.filter(rows, "", false, false, false).isEmpty())
    }

    @Test
    fun `sorting orders and breaks ties by name`() {
        val rows = listOf(
            row("p1", "banana", size = 5, inst = 1, upd = 9), row("p2", "Apple", size = 5, inst = 3, upd = 2),
            row("p3", "cherry", size = 9, inst = 2, upd = 5)
        )
        assertEquals(listOf("Apple", "banana", "cherry"), AppControlRules.sort(rows, AppSort.NAME).map { it.label })
        assertEquals(listOf("cherry", "Apple", "banana"), AppControlRules.sort(rows, AppSort.SIZE).map { it.label })
        assertEquals(listOf("Apple", "cherry", "banana"), AppControlRules.sort(rows, AppSort.INSTALLED).map { it.label })
        assertEquals(listOf("banana", "cherry", "Apple"), AppControlRules.sort(rows, AppSort.UPDATED).map { it.label })
    }
}
