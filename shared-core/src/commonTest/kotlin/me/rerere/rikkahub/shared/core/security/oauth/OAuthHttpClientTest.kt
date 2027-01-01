package me.rerere.rikkahub.shared.core.security.oauth

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.headersOf
import io.ktor.http.content.TextContent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class OAuthHttpClientTest {
    @Test
    fun authorizationUrlEncodesStandardAndAdditionalQueryParameters() {
        val url = OAuthHttpClient(HttpClient(MockEngine { error("No request expected") })).buildAuthorizationUrl(
            AuthorizationUrlRequest(
                authorizationEndpoint = "https://issuer.test/authorize?tenant=one",
                clientId = "client id",
                redirectUri = "app://callback/path",
                pkce = Pkce("verifier", "challenge"),
                state = "opaque-state",
                scope = "profile email",
                resources = listOf("resource:one", "resource:two"),
                additionalParameters = mapOf("prompt" to "login"),
            ),
        )
        val parsed = io.ktor.http.Url(url)
        assertEquals("one", parsed.parameters["tenant"])
        assertEquals("code", parsed.parameters["response_type"])
        assertEquals("client id", parsed.parameters["client_id"])
        assertEquals("app://callback/path", parsed.parameters["redirect_uri"])
        assertEquals("challenge", parsed.parameters["code_challenge"])
        assertEquals("S256", parsed.parameters["code_challenge_method"])
        assertEquals("opaque-state", parsed.parameters["state"])
        assertEquals("profile email", parsed.parameters["scope"])
        assertEquals(listOf("resource:one", "resource:two"), parsed.parameters.getAll("resource"))
        assertEquals("login", parsed.parameters["prompt"])
    }

    @Test
    fun authorizationAdditionalParametersCannotOverrideStateOrClientBinding() {
        val url = OAuthHttpClient(HttpClient(MockEngine { error("No request expected") })).buildAuthorizationUrl(
            AuthorizationUrlRequest(
                authorizationEndpoint = "https://issuer.test/authorize",
                clientId = "configured-client",
                redirectUri = "app://callback",
                pkce = Pkce("verifier", "challenge"),
                state = "fresh-state",
                additionalParameters = mapOf(
                    "state" to "attacker-state",
                    "client_id" to "other-client",
                    "redirect_uri" to "https://attacker.test/callback",
                    "code_challenge" to "other-challenge",
                    "prompt" to "login",
                ),
            ),
        )
        val parsed = io.ktor.http.Url(url)

        assertEquals(listOf("fresh-state"), parsed.parameters.getAll("state"))
        assertEquals(listOf("configured-client"), parsed.parameters.getAll("client_id"))
        assertEquals(listOf("app://callback"), parsed.parameters.getAll("redirect_uri"))
        assertEquals(listOf("challenge"), parsed.parameters.getAll("code_challenge"))
        assertEquals("login", parsed.parameters["prompt"])
    }

    @Test
    fun authorizationCodeExchangeUsesFormEncodingAndParsesTokenResponse() = runTest {
        var body = ""
        var contentType: String? = null
        val client = HttpClient(MockEngine { request ->
            val textBody = request.body as TextContent
            body = textBody.text
            contentType = textBody.contentType.toString()
            respond(
                """{"access_token":"access","refresh_token":"refresh","expires_in":3600}""",
                headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
            )
        })
        try {
            val token = OAuthHttpClient(client).exchangeAuthorizationCode(
                AuthorizationCodeTokenRequest(
                    tokenEndpoint = "https://issuer.test/token",
                    clientId = "client id",
                    code = "auth code",
                    codeVerifier = "verifier-value",
                    redirectUri = "app://callback",
                    clientSecret = "secret",
                    resources = listOf("r1", "r2"),
                    additionalParameters = mapOf("audience" to "api one"),
                ),
            )
            assertTrue(contentType.orEmpty().startsWith(ContentType.Application.FormUrlEncoded.toString()))
            assertTrue(body.contains("grant_type=authorization_code"))
            assertTrue(body.contains("code=auth+code"))
            assertTrue(body.contains("client_id=client+id"))
            assertTrue(body.contains("code_verifier=verifier-value"))
            assertEquals(2, body.split("resource=").size - 1)
            assertEquals("access", token.accessToken)
            assertEquals("refresh", token.refreshToken)
            assertEquals(3600L, token.expiresIn)
        } finally { client.close() }
    }

    @Test
    fun tokenAdditionalParametersCannotReplaceOAuthGrantCredentials() = runTest {
        val bodies = mutableListOf<String>()
        val client = HttpClient(MockEngine { request ->
            bodies += (request.body as TextContent).text
            respond("""{"access_token":"access"}""")
        })
        try {
            OAuthHttpClient(client).exchangeAuthorizationCode(
                AuthorizationCodeTokenRequest(
                    tokenEndpoint = "https://issuer.test/token",
                    clientId = "configured-client",
                    code = "received-code",
                    codeVerifier = "pkce-verifier",
                    redirectUri = "app://callback",
                    additionalParameters = mapOf(
                        "grant_type" to "client_credentials",
                        "code" to "attacker-code",
                        "client_id" to "other-client",
                        "code_verifier" to "attacker-verifier",
                    ),
                ),
            )
            OAuthHttpClient(client).refreshToken(
                RefreshTokenRequest(
                    tokenEndpoint = "https://issuer.test/token",
                    clientId = "configured-client",
                    refreshToken = "stored-refresh",
                    additionalParameters = mapOf(
                        "grant_type" to "client_credentials",
                        "refresh_token" to "attacker-refresh",
                        "client_id" to "other-client",
                    ),
                ),
            )

            val body = bodies[0]
            assertEquals(1, body.split("grant_type=").size - 1)
            assertTrue(body.contains("grant_type=authorization_code"))
            assertTrue(body.contains("code=received-code"))
            assertTrue(body.contains("client_id=configured-client"))
            assertTrue(body.contains("code_verifier=pkce-verifier"))
            assertTrue(!body.contains("attacker-"))
            assertTrue(!body.contains("other-client"))

            val refreshBody = bodies[1]
            assertEquals(1, refreshBody.split("grant_type=").size - 1)
            assertTrue(refreshBody.contains("grant_type=refresh_token"))
            assertTrue(refreshBody.contains("refresh_token=stored-refresh"))
            assertTrue(refreshBody.contains("client_id=configured-client"))
            assertTrue(!refreshBody.contains("attacker-"))
            assertTrue(!refreshBody.contains("other-client"))
        } finally {
            client.close()
        }
    }

    @Test
    fun refreshSupportsFormAndJsonEncoding() = runTest {
        val bodies = mutableListOf<String>()
        val types = mutableListOf<String?>()
        val client = HttpClient(MockEngine { request ->
            val textBody = request.body as TextContent
            bodies += textBody.text
            types += textBody.contentType.toString()
            respond("""{"access_token":"next"}""", headers = headersOf(HttpHeaders.ContentType, "application/json"))
        })
        try {
            val oauth = OAuthHttpClient(client)
            val base = RefreshTokenRequest(
                tokenEndpoint = "https://issuer.test/token",
                clientId = "client",
                refreshToken = "refresh",
                resources = listOf("r1", "r2"),
                additionalParameters = mapOf("audience" to "api"),
            )
            oauth.refreshToken(base.copy(encoding = OAuthTokenEncoding.FORM))
            oauth.refreshToken(base.copy(encoding = OAuthTokenEncoding.JSON))

            assertTrue(types[0].orEmpty().startsWith(ContentType.Application.FormUrlEncoded.toString()))
            assertTrue(types[1].orEmpty().startsWith(ContentType.Application.Json.toString()))
            assertTrue(bodies[0].contains("grant_type=refresh_token"))
            val jsonBody = Json.parseToJsonElement(bodies[1]).jsonObject
            assertEquals("refresh_token", jsonBody["grant_type"]!!.jsonPrimitive.content)
            assertEquals("refresh", jsonBody["refresh_token"]!!.jsonPrimitive.content)
            assertEquals("r2", jsonBody["resource"]!!.jsonPrimitive.content)
            assertEquals("api", jsonBody["audience"]!!.jsonPrimitive.content)
        } finally { client.close() }
    }

    @Test
    fun tokenHttpErrorsExposeOnlyStatus() = runTest {
        val client = HttpClient(MockEngine {
            respond("body-secret", io.ktor.http.HttpStatusCode.Unauthorized)
        })
        try {
            val error = assertFailsWith<OAuthHttpException> {
                OAuthHttpClient(client).refreshToken(
                    RefreshTokenRequest("https://issuer.test/token", "client", "refresh"),
                )
            }
            assertEquals(401, error.statusCode)
            assertTrue(!error.message.orEmpty().contains("body-secret"))
        } finally { client.close() }
    }
}
