package xyz.mdhv.formanalyser.app.ai

import java.net.InetAddress
import java.net.ServerSocket
import kotlin.concurrent.thread
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import xyz.mdhv.formanalyser.app.ai.providers.AnthropicClient
import xyz.mdhv.formanalyser.app.ai.providers.DeepSeekClient
import xyz.mdhv.formanalyser.app.ai.providers.GoogleClient
import xyz.mdhv.formanalyser.app.ai.providers.OpenAiClient
import xyz.mdhv.formanalyser.coach.ChatMessage
import xyz.mdhv.formanalyser.coach.CompletionRequest
import xyz.mdhv.formanalyser.coach.CompletionResult
import xyz.mdhv.formanalyser.coach.LlmClient
import xyz.mdhv.formanalyser.coach.LlmErrorKind
import xyz.mdhv.formanalyser.coach.MessageRole
import xyz.mdhv.formanalyser.coach.ModelRegistry
import xyz.mdhv.formanalyser.coach.Provider
import xyz.mdhv.formanalyser.coach.StreamDirective

/**
 * Sends each online client's real request over a real socket to a small server here, and reads back a
 * reply in the shape the provider documents. It holds the requests to what current models accept, but
 * it can't prove that a provider still answers this way: that takes a real key.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ProviderClientsTest {
    private class Received(val path: String, val headers: Map<String, String>, val body: JSONObject)

    private lateinit var server: ServerSocket
    private lateinit var reply: String
    private var status = "200 OK"
    @Volatile private lateinit var received: Received
    private val base get() = "http://127.0.0.1:${server.localPort}"

    @Before
    fun setUp() {
        server = ServerSocket(0, 5, InetAddress.getByName("127.0.0.1"))
        thread(isDaemon = true) {
            while (!server.isClosed) runCatching {
                server.accept().use { socket ->
                    val input = socket.getInputStream()
                    fun line(): String {
                        val out = StringBuilder()
                        while (true) {
                            val c = input.read()
                            if (c == -1 || c == '\n'.code) return out.toString().trimEnd('\r')
                            out.append(c.toChar())
                        }
                    }
                    val path = line().split(" ")[1]
                    val headers =
                        generateSequence { line().takeIf(String::isNotEmpty) }
                            .associate { it.substringBefore(":").lowercase() to it.substringAfter(":").trim() }
                    val body = ByteArray(headers.getValue("content-length").toInt())
                    var read = 0
                    while (read < body.size) read += input.read(body, read, body.size - read)
                    received = Received(path, headers, JSONObject(String(body, Charsets.UTF_8)))
                    val bytes = reply.toByteArray()
                    socket.getOutputStream().apply {
                        write("HTTP/1.1 $status\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n".toByteArray())
                        write(bytes)
                        flush()
                    }
                }
            }
        }
    }

    @After
    fun tearDown() = server.close()

    private fun request(provider: Provider) =
        CompletionRequest(
            ModelRegistry.byProvider(provider).first(),
            listOf(ChatMessage(MessageRole.SYSTEM, "Rules"), ChatMessage(MessageRole.USER, "Facts")),
        )

    private fun stream(client: LlmClient, provider: Provider, vararg frames: String): CompletionResult {
        reply =
            frames.joinToString("") { frame ->
                // Anthropic names each event; the others send bare data lines.
                val name = Regex("^\\{\"type\":\"(\\w+)\"").find(frame)?.groupValues?.get(1)
                (if (name != null) "event: $name\n" else "") + "data: $frame\n\n"
            }
        return client.stream(request(provider)) { StreamDirective.CONTINUE }
    }

    private fun success(result: CompletionResult) =
        (result as? CompletionResult.Success ?: error("expected an answer, got $result")).response

    private fun failure(result: CompletionResult) =
        (result as? CompletionResult.Failure ?: error("expected a failure, got $result")).error

    @Test
    fun anthropic_sendsWhatCurrentModelsAcceptAndSkipsThinking() {
        val answer =
            success(
                stream(
                    AnthropicClient({ "secret" }, "$base/v1/messages"),
                    Provider.ANTHROPIC,
                    """{"type":"message_start","message":{"model":"claude-sonnet-5-6","usage":{"input_tokens":40}}}""",
                    """{"type":"content_block_start","index":0,"content_block":{"type":"thinking","thinking":""}}""",
                    """{"type":"content_block_delta","index":0,"delta":{"type":"signature_delta","signature":"x"}}""",
                    """{"type":"content_block_stop","index":0}""",
                    """{"type":"content_block_start","index":1,"content_block":{"type":"text","text":""}}""",
                    """{"type":"content_block_delta","index":1,"delta":{"type":"text_delta","text":"Rest "}}""",
                    """{"type":"content_block_delta","index":1,"delta":{"type":"text_delta","text":"today."}}""",
                    """{"type":"message_delta","delta":{"stop_reason":"end_turn"},"usage":{"output_tokens":9}}""",
                    """{"type":"message_stop"}""",
                ),
            )
        assertEquals("Rest today.", answer.text)
        assertEquals(40, answer.inputTokens)
        assertEquals(9, answer.outputTokens)
        assertFalse(answer.truncated)
        assertEquals("secret", received.headers["x-api-key"])
        assertEquals("2026-10-21", received.headers["anthropic-version"])
        assertFalse(received.body.has("temperature"))
        assertEquals("low", received.body.getJSONObject("output_config").getString("effort"))
        assertEquals("Rules", received.body.getString("system"))
        assertTrue("room to think before answering", received.body.getInt("max_tokens") >= 8_000)
    }

    @Test
    fun anthropic_refusalIsNotShownAsAnAnswer() {
        val client = AnthropicClient({ "secret" }, "$base/v1/messages")
        reply = """{"model":"claude-sonnet-5-6","content":[],"stop_reason":"refusal"}"""
        assertEquals(LlmErrorKind.CONTENT_FILTERED, failure(client.complete(request(Provider.ANTHROPIC))).kind)
        val streamed =
            stream(client, Provider.ANTHROPIC, """{"type":"message_delta","delta":{"stop_reason":"refusal"},"usage":{"output_tokens":1}}""")
        assertEquals(LlmErrorKind.CONTENT_FILTERED, failure(streamed).kind)
    }

    @Test
    fun openAi_usesTheReasoningModelParameters() {
        val answer =
            success(
                stream(
                    OpenAiClient({ "secret" }, "$base/v1/chat/completions"),
                    Provider.OPENAI,
                    """{"model":"gpt-6.2-sol","choices":[{"delta":{"content":"Half an"}}]}""",
                    """{"choices":[{"delta":{},"finish_reason":"length"}]}""",
                    """{"choices":[],"usage":{"prompt_tokens":40,"completion_tokens":9}}""",
                    "[DONE]",
                ),
            )
        assertEquals("Half an", answer.text)
        assertTrue("the token cap cut it", answer.truncated)
        assertEquals("Bearer secret", received.headers["authorization"])
        assertFalse(received.body.has("temperature"))
        assertFalse(received.body.has("max_tokens"))
        assertTrue(received.body.getInt("max_completion_tokens") >= 8_000)
    }

    @Test
    fun google_keepsTheKeyOutOfTheAddress() {
        val answer =
            success(
                stream(
                    GoogleClient({ "secret" }, "$base/v1beta/models/"),
                    Provider.GOOGLE,
                    """{"candidates":[{"content":{"role":"model","parts":[{"text":"Rest today."}]},"finishReason":"STOP"}],"usageMetadata":{"promptTokenCount":40,"candidatesTokenCount":4,"thoughtsTokenCount":5}}""",
                ),
            )
        assertEquals("Rest today.", answer.text)
        assertEquals(9, answer.outputTokens)
        assertEquals("/v1beta/models/gemini-3.8-flash:streamGenerateContent?alt=sse", received.path)
        assertEquals("secret", received.headers["x-goog-api-key"])
        assertFalse(received.body.getJSONObject("generationConfig").has("temperature"))
    }

    @Test
    fun deepSeek_neverShowsItsReasoning() {
        val answer =
            success(
                stream(
                    DeepSeekClient({ "secret" }, "$base/v1/chat/completions"),
                    Provider.DEEPSEEK,
                    """{"model":"deepseek-flash","choices":[{"delta":{"reasoning_content":"Hmm"}}]}""",
                    """{"choices":[{"delta":{"content":"Rest today."},"finish_reason":"stop"}]}""",
                    "[DONE]",
                ),
            )
        assertEquals("Rest today.", answer.text)
        assertFalse(received.body.has("temperature"))
    }

    @Test
    fun aWrongKeyShowsTheProvidersOwnMessage() {
        status = "401 Unauthorized"
        reply = """{"error":{"type":"authentication_error","message":"invalid x-api-key"}}"""
        val error =
            failure(
                AnthropicClient({ "wrong" }, "$base/v1/messages")
                    .stream(request(Provider.ANTHROPIC)) { StreamDirective.CONTINUE },
            )
        assertEquals("invalid x-api-key", error.message)
    }

    @Test
    fun noConnectionIsSaidInPlainWords() {
        val gone = base
        server.close()
        val error = failure(OpenAiClient({ "secret" }, "$gone/v1").stream(request(Provider.OPENAI)) { StreamDirective.CONTINUE })
        assertEquals(LlmErrorKind.NETWORK, error.kind)
        assertEquals("The connection to the provider broke. Try again.", error.message)
    }
}
