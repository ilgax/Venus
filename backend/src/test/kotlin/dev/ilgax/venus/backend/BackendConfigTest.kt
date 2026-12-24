package dev.ilgax.venus.backend

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class BackendConfigTest {
    @Test
    fun `defaults match current Venus config defaults`() {
        val config = BackendConfig()

        assertEquals(1, config.maxUsers)
        assertEquals(60, config.authTimeoutSeconds)
        assertEquals(emptyList(), config.files.roots)
        assertEquals(1_073_741_824L, config.files.reservedFreeBytes)
    }

    @Test
    fun `rejects non-positive values`() {
        assertFailsWith<IllegalArgumentException> {
            BackendConfig(maxUsers = 0)
        }
        assertFailsWith<IllegalArgumentException> {
            BackendConfig(authTimeoutSeconds = 0)
        }
    }

    @Test
    fun `an old max_users comment is replaced and nothing else changes`() {
        val old = "# Venus configuration\r\n# max_users: maximum number of concurrent active Venus sessions\r\nmax_users: 3\r\n# mine\r\n"

        val updated = BackendConfig.withCurrentMaxUsersComment(old)

        assertEquals(
            "# Venus configuration\r\n" + BackendConfig.MAX_USERS_COMMENT.replace("\n", "\r\n") + "\r\nmax_users: 3\r\n# mine\r\n",
            updated,
        )
        assertNull(BackendConfig.withCurrentMaxUsersComment(updated!!), "an up to date file is left alone")
        assertNull(BackendConfig.withCurrentMaxUsersComment("max_users: 1\n"))
    }
}
