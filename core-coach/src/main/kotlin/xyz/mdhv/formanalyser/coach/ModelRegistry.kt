package xyz.mdhv.formanalyser.coach

/**
 * Where a model runs / who is billed.
 *
 * ANTHROPIC/OPENAI/GOOGLE/DEEPSEEK are hosted clouds (bring-your-own-key). ON_DEVICE runs locally
 * on the athlete's phone. OTHER is the extensibility seam for a provider the Android layer wires up
 * later (a self-hosted endpoint, another BYOK cloud) without touching this module.
 */
enum class Provider(val company: String) {
    ANTHROPIC("Anthropic"),
    OPENAI("OpenAI"),
    GOOGLE("Google"),
    DEEPSEEK("DeepSeek"),
    ON_DEVICE("this phone"),
    OTHER("another provider"),
}

/** Execution locus: a hosted CLOUD endpoint vs a local ON_DEVICE runtime. */
enum class ModelKind {
    CLOUD,
    ON_DEVICE,
}

/**
 * A single allowed coaching model.
 *
 * The product law: there is **no free hosted-chat tier**. Every model is either a CLOUD model the
 * athlete reaches with *their own* API key ([requiresByok] = true) or an ON_DEVICE model that runs
 * locally ([requiresByok] = false). A CLOUD model that did not require a key would be a free hosted
 * tier — [isFreeHostedChat] flags exactly that shape so a test can assert the registry has none.
 */
data class CoachModel(
    val id: String,
    val provider: Provider,
    val displayName: String,
    val kind: ModelKind,
    val requiresByok: Boolean,
    val approxContextTokens: Int,
) {
    /**
     * True iff this were a free, hosted chat tier — a CLOUD model needing no key. Must be false.
     */
    val isFreeHostedChat: Boolean
        get() = kind == ModelKind.CLOUD && !requiresByok
}

/**
 * The allow-list of models the coach may drive. Provider-agnostic: this module never speaks HTTP;
 * the Android layer selects an entry and hands it to an [LlmClient]. The cloud ids were checked
 * against each provider's own model page on 2026-12-23. Providers retire ids within months, so check
 * them again before every release; an athlete can check theirs in Settings.
 */
object ModelRegistry {
    val models =
        listOf(
            // ── Anthropic (BYOK cloud) ──────────────────────────────────────────
            CoachModel("claude-sonnet-5-6", Provider.ANTHROPIC, "Claude Sonnet 5.6", ModelKind.CLOUD, true, 1_000_000),
            CoachModel("claude-haiku-5-5", Provider.ANTHROPIC, "Claude Haiku 5.5", ModelKind.CLOUD, true, 1_000_000),
            CoachModel("claude-opus-5-5", Provider.ANTHROPIC, "Claude Opus 5.5", ModelKind.CLOUD, true, 1_000_000),
            // ── OpenAI (BYOK cloud) ─────────────────────────────────────────────
            CoachModel("gpt-6.2-sol", Provider.OPENAI, "GPT-6.2 Sol", ModelKind.CLOUD, true, 1_050_000),
            CoachModel("gpt-6-luna", Provider.OPENAI, "GPT-6 Luna", ModelKind.CLOUD, true, 1_050_000),
            // ── Google (BYOK cloud) ─────────────────────────────────────────────
            CoachModel("gemini-3.8-flash", Provider.GOOGLE, "Gemini 3.8 Flash", ModelKind.CLOUD, true, 1_000_000),
            CoachModel("gemini-3.5-flash-lite", Provider.GOOGLE, "Gemini 3.5 Flash-Lite", ModelKind.CLOUD, true, 1_000_000),
            // ── DeepSeek (BYOK cloud) ───────────────────────────────────────────
            CoachModel("deepseek-flash", Provider.DEEPSEEK, "DeepSeek Flash", ModelKind.CLOUD, true, 1_000_000),
            CoachModel("deepseek-v4-pro", Provider.DEEPSEEK, "DeepSeek V4 Pro", ModelKind.CLOUD, true, 1_000_000),
            // ── On-device (local, no key) ───────────────────────────────────────
            CoachModel(
                "gemma-3n-e4b",
                Provider.ON_DEVICE,
                "Gemma 3n E4B (on-device)",
                ModelKind.ON_DEVICE,
                false,
                8_192,
            ),
            CoachModel(
                "gemma-3n-e2b",
                Provider.ON_DEVICE,
                "Gemma 3n E2B (on-device)",
                ModelKind.ON_DEVICE,
                false,
                4_096,
            ),
        )
    private val byId = models.associateBy { it.id }

    fun byId(id: String) = byId[id]

    fun byProvider(provider: Provider) = models.filter { it.provider == provider }

    /** Cloud models — all bring-your-own-key. */
    fun cloudModels() = models.filter { it.kind == ModelKind.CLOUD }

    /** Local models — no key, safe destination for richer facts. */
    fun onDeviceModels() = models.filter { it.kind == ModelKind.ON_DEVICE }

    /**
     * The invariant, exposed for callers as well as tests: there is no free hosted-chat tier — no
     * CLOUD model is reachable without the athlete's own key.
     */
    fun hasFreeHostedTier() = models.any { it.isFreeHostedChat }
}
