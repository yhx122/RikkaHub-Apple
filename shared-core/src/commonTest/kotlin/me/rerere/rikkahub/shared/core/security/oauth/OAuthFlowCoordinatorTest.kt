package me.rerere.rikkahub.shared.core.security.oauth

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpStatusCode
import io.ktor.http.Url
import io.ktor.http.headersOf
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class OAuthFlowCoordinatorTest {
    @Test
    fun pendingPkceSessionCanBeRestoredAfterProcessDeathAndConsumedOnce() = runTest {
        var requests = 0
        var saves = 0
        var now = 10_000L
        val store = InMemoryPendingOAuthStore()
        val client = HttpClient(MockEngine {
            requests++
            respond("""{"access_token":"access"}""", headers = headersOf("Content-Type", "application/json"))
        })
        try {
            val coordinator = coordinator(client) { _, _ -> saves++; true }
            val originalRegistry = OAuthPendingSessionRegistry(
                nowMillis = { now },
                pendingSessionStore = store,
                recoveryCoordinator = coordinator,
            )
            val session = coordinator.begin(request().copy(clientSecret = "private-client-secret"))
            assertTrue(originalRegistry.register(session))
            assertTrue(store.payload!!.contains("private-client-secret"))
            val state = Url(session.authorizationUrl).parameters["state"]!!

            // A new registry models a process relaunch while the system browser is active.
            val relaunchedRegistry = OAuthPendingSessionRegistry(
                nowMillis = { now },
                pendingSessionStore = store,
                recoveryCoordinator = coordinator,
            )
            assertTrue(relaunchedRegistry.hasPendingSession)
            assertEquals(
                OAuthFlowResult.Stored,
                relaunchedRegistry.deliver("app://callback/path?code=auth-code&state=$state"),
            )
            assertEquals(null, store.payload)
            assertEquals(OAuthFlowResult.InvalidCallback, relaunchedRegistry.deliver("app://callback/path?code=auth-code&state=$state"))
            assertEquals(1, requests)
            assertEquals(1, saves)
        } finally { client.close() }
    }

    @Test
    fun coldStartMalformedCallbackConsumesPersistedSessionBeforeValidation() = runTest {
        var requests = 0
        var now = 20_000L
        val store = InMemoryPendingOAuthStore()
        val client = HttpClient(MockEngine {
            requests++
            respond("""{"access_token":"access"}""", headers = headersOf("Content-Type", "application/json"))
        })
        try {
            val coordinator = coordinator(client) { _, _ -> true }
            val session = coordinator.begin(request())
            val state = Url(session.authorizationUrl).parameters["state"]!!
            val initial = OAuthPendingSessionRegistry(nowMillis = { now }, pendingSessionStore = store, recoveryCoordinator = coordinator)
            assertTrue(initial.register(session))
            val relaunched = OAuthPendingSessionRegistry(nowMillis = { now }, pendingSessionStore = store, recoveryCoordinator = coordinator)

            assertEquals(OAuthFlowResult.InvalidCallback, relaunched.deliver("not a uri"))
            assertEquals(null, store.payload)
            assertEquals(OAuthFlowResult.InvalidCallback, relaunched.deliver("app://callback/path?code=auth-code&state=$state"))
            assertEquals(0, requests)
        } finally { client.close() }
    }

    @Test
    fun pendingSessionIsNotRegisteredWhenSecurePersistenceFails() = runTest {
        val store = InMemoryPendingOAuthStore(saveSucceeds = false)
        val client = HttpClient(MockEngine {
            error("No callback should be exchanged")
        })
        try {
            val coordinator = coordinator(client) { _, _ -> true }
            val registry = OAuthPendingSessionRegistry(pendingSessionStore = store, recoveryCoordinator = coordinator)
            assertFalse(registry.register(coordinator.begin(request())))
            assertFalse(registry.hasPendingSession)
        } finally { client.close() }
    }

    @Test
    fun coldStartExpiredSessionIsDeletedWithoutExchange() = runTest {
        var now = 100L
        var requests = 0
        val store = InMemoryPendingOAuthStore()
        val client = HttpClient(MockEngine {
            requests++
            respond("""{"access_token":"access"}""", headers = headersOf("Content-Type", "application/json"))
        })
        try {
            val coordinator = coordinator(client) { _, _ -> true }
            val initial = OAuthPendingSessionRegistry(
                nowMillis = { now }, pendingSessionLifetimeMillis = 50,
                pendingSessionStore = store, recoveryCoordinator = coordinator,
            )
            val session = coordinator.begin(request())
            val state = Url(session.authorizationUrl).parameters["state"]!!
            assertTrue(initial.register(session))
            now = 150
            val relaunched = OAuthPendingSessionRegistry(
                nowMillis = { now }, pendingSessionLifetimeMillis = 50,
                pendingSessionStore = store, recoveryCoordinator = coordinator,
            )
            assertEquals(OAuthFlowResult.InvalidCallback, relaunched.deliver("app://callback/path?code=auth-code&state=$state"))
            assertEquals(null, store.payload)
            assertEquals(0, requests)
        } finally { client.close() }
    }

    @Test
    fun coldStartPendingSessionCanBeCancelledAndCleared() = runTest {
        var now = 30_000L
        val store = InMemoryPendingOAuthStore()
        val client = HttpClient(MockEngine { error("No callback should be exchanged") })
        try {
            val coordinator = coordinator(client) { _, _ -> true }
            val initial = OAuthPendingSessionRegistry(
                nowMillis = { now },
                pendingSessionStore = store,
                recoveryCoordinator = coordinator,
            )
            assertTrue(initial.register(coordinator.begin(request())))

            val relaunched = OAuthPendingSessionRegistry(
                nowMillis = { now },
                pendingSessionStore = store,
                recoveryCoordinator = coordinator,
            )
            assertTrue(relaunched.cancel())
            assertFalse(relaunched.hasPendingSession)
            assertEquals(OAuthFlowResult.Cancelled, relaunched.lastResult.value)
        } finally { client.close() }
    }

    @Test
    fun pendingRegistryExpiresAbandonedTransactionsBeforeDeliveringCallback() = runTest {
        var now = 100L
        var requests = 0
        var saves = 0
        val client = HttpClient(MockEngine {
            requests++
            respond("""{"access_token":"access"}""", headers = headersOf("Content-Type", "application/json"))
        })
        try {
            val registry = OAuthPendingSessionRegistry(nowMillis = { now }, pendingSessionLifetimeMillis = 50)
            val session = coordinator(client) { _, _ -> saves++; true }.begin(request())
            registry.register(session)
            val state = Url(session.authorizationUrl).parameters["state"]!!

            now = 149
            assertTrue(registry.hasPendingSession)
            now = 150
            assertFalse(registry.hasPendingSession)
            assertEquals(
                OAuthFlowResult.InvalidCallback,
                registry.deliver("app://callback/path?code=auth-code&state=$state"),
            )
            assertEquals(OAuthFlowResult.InvalidCallback, registry.lastResult.value)
            assertEquals(0, requests)
            assertEquals(0, saves)
        } finally { client.close() }
    }

    @Test
    fun concurrentDuplicateCallbacksClaimOnePendingSessionAndExchangeOnce() = runTest {
        var requests = 0
        var saves = 0
        val exchangeStarted = CompletableDeferred<Unit>()
        val allowExchangeToFinish = CompletableDeferred<Unit>()
        val client = HttpClient(MockEngine {
            requests++
            exchangeStarted.complete(Unit)
            allowExchangeToFinish.await()
            respond("""{"access_token":"access"}""", headers = headersOf("Content-Type", "application/json"))
        })
        try {
            val registry = OAuthPendingSessionRegistry()
            val session = coordinator(client) { _, _ -> saves++; true }.begin(request())
            registry.register(session)
            val state = Url(session.authorizationUrl).parameters["state"]!!
            val callback = "app://callback/path?code=auth-code&state=$state"

            val first = async(Dispatchers.Default) { registry.deliver(callback) }
            exchangeStarted.await()
            val duplicate = async(Dispatchers.Default) { registry.deliver(callback) }
            assertEquals(OAuthFlowResult.InvalidCallback, duplicate.await())
            allowExchangeToFinish.complete(Unit)

            assertEquals(OAuthFlowResult.Stored, first.await())
            assertEquals(1, requests)
            assertEquals(1, saves)
        } finally {
            allowExchangeToFinish.complete(Unit)
            client.close()
        }
    }

    @Test
    fun cancellingPendingFlowPublishesOnceAndRejectsItsLaterCallback() = runTest {
        var requests = 0
        var saves = 0
        val client = HttpClient(MockEngine {
            requests++
            respond("""{"access_token":"access"}""", headers = headersOf("Content-Type", "application/json"))
        })
        try {
            val registry = OAuthPendingSessionRegistry()
            val session = coordinator(client) { _, _ -> saves++; true }.begin(request())
            registry.register(session)
            assertTrue(registry.hasPendingSession)
            val state = Url(session.authorizationUrl).parameters["state"]!!

            assertTrue(registry.cancel())
            assertFalse(registry.hasPendingSession)
            assertEquals(OAuthFlowResult.Cancelled, registry.lastResult.value)
            assertFalse(registry.cancel())
            assertEquals(OAuthFlowResult.Cancelled, registry.lastResult.value)
            assertEquals(
                OAuthFlowResult.InvalidCallback,
                registry.deliver("app://callback/path?code=auth-code&state=$state"),
            )
            assertEquals(OAuthFlowResult.Cancelled, registry.lastResult.value)
            assertEquals(0, requests)
            assertEquals(0, saves)
        } finally { client.close() }
    }

    @Test
    fun pendingRegistryConsumesOneSessionAndRejectsMalformedOrUnmatchedCallbacks() = runTest {
        var requests = 0
        val client = HttpClient(MockEngine {
            requests++
            respond("""{"access_token":"access"}""", headers = headersOf("Content-Type", "application/json"))
        })
        var saves = 0
        try {
            val registry = OAuthPendingSessionRegistry()
            assertEquals(OAuthFlowResult.InvalidCallback, registry.deliver("not a uri"))

            val session = coordinator(client) { _, _ -> saves++; true }.begin(request())
            registry.register(session)
            assertTrue(registry.hasPendingSession)
            val state = Url(session.authorizationUrl).parameters["state"]!!
            assertEquals(OAuthFlowResult.InvalidCallback, registry.deliver("not a uri"))
            assertEquals(OAuthFlowResult.InvalidCallback, registry.deliver("app://callback/path?code=auth-code&state=$state"))
            assertEquals(0, requests)
            assertEquals(0, saves)

            val nextSession = coordinator(client) { _, _ -> saves++; true }.begin(request())
            registry.register(nextSession)
            val nextState = Url(nextSession.authorizationUrl).parameters["state"]!!
            assertEquals(OAuthFlowResult.Stored, registry.deliver("app://callback/path?code=auth-code&state=$nextState"))
            assertFalse(registry.hasPendingSession)
            assertEquals(OAuthFlowResult.InvalidCallback, registry.deliver("app://callback/path?code=auth-code&state=$nextState"))
            assertEquals(1, requests)
            assertEquals(1, saves)
        } finally { client.close() }
    }

    @Test
    fun successfulCallbackExchangesAndSavesTokenOnce() = runTest {
        var requests = 0
        val client = HttpClient(MockEngine { request ->
            requests++
            val body = (request.body as io.ktor.http.content.TextContent).text
            check(body.contains("code=auth-code"))
            check(body.contains("code_verifier="))
            respond("""{"access_token":"access","refresh_token":"refresh"}""", headers = headersOf("Content-Type", "application/json"))
        })
        val saved = mutableListOf<Pair<String, OAuthTokenResponse>>()
        try {
            val session = coordinator(client) { id, token -> saved += id to token; true }.begin(request())
            val state = Url(session.authorizationUrl).parameters["state"]!!
            val callback = "app://callback/path?code=auth-code&state=$state"

            assertEquals(OAuthFlowResult.Stored, session.complete(callback))
            assertEquals(OAuthFlowResult.InvalidCallback, session.complete(callback))
            assertEquals(1, requests)
            assertEquals("provider", saved.single().first)
            assertEquals("access", saved.single().second.accessToken)
        } finally { client.close() }
    }

    @Test
    fun stateMismatchAndProviderRejectionDoNotExchangeOrStore() = runTest {
        var requests = 0
        val client = HttpClient(MockEngine {
            requests++
            respond("unexpected", HttpStatusCode.OK)
        })
        var saves = 0
        try {
            val makeSession = { coordinator(client) { _, _ -> saves++; true }.begin(request()) }
            val mismatchSession = makeSession()
            assertEquals(OAuthFlowResult.StateMismatch, mismatchSession.complete("app://callback/path?code=secret&state=wrong"))
            val rejectedSession = makeSession()
            val state = Url(rejectedSession.authorizationUrl).parameters["state"]!!
            assertEquals(OAuthFlowResult.ProviderRejected, rejectedSession.complete("app://callback/path?error=access_denied&state=$state"))
            assertEquals(0, requests)
            assertEquals(0, saves)
        } finally { client.close() }
    }

    @Test
    fun secureStoreFailureIsReportedAfterSuccessfulTokenExchange() = runTest {
        val client = HttpClient(MockEngine {
            respond("""{"access_token":"access"}""", headers = headersOf("Content-Type", "application/json"))
        })
        try {
            val session = coordinator(client) { _, _ -> false }.begin(request())
            val state = Url(session.authorizationUrl).parameters["state"]!!
            assertEquals(OAuthFlowResult.SecureStoreFailed, session.complete("app://callback/path?code=auth-code&state=$state"))
        } finally { client.close() }
    }

    private fun coordinator(client: HttpClient, save: suspend (String, OAuthTokenResponse) -> Boolean) =
        OAuthFlowCoordinator(DeterministicCrypto(), OAuthHttpClient(client), OAuthCredentialStore(save))

    private fun request() = OAuthFlowRequest(
        providerId = "provider",
        authorizationEndpoint = "https://issuer.test/authorize",
        tokenEndpoint = "https://issuer.test/token",
        clientId = "client",
        redirectUri = "app://callback/path",
    )

    private class DeterministicCrypto : OAuthPkceCrypto {
        private var counter = 0
        override fun secureRandomBytes(size: Int): ByteArray = ByteArray(size) { (it + counter++).toByte() }
        override fun sha256(data: ByteArray): ByteArray = ByteArray(32) { 7 }
    }

    private class InMemoryPendingOAuthStore(private val saveSucceeds: Boolean = true) : OAuthPendingSessionStore {
        var payload: String? = null
            private set

        override fun save(payload: String): Boolean {
            if (!saveSucceeds) return false
            this.payload = payload
            return true
        }

        override fun consume(): String? = payload.also { payload = null }

        override fun clear(): Boolean {
            payload = null
            return true
        }

        override fun hasPending(): Boolean = payload != null
    }
}
