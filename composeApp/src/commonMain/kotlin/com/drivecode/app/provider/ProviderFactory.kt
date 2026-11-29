package com.drivecode.app.provider

import com.drivecode.app.model.AppSettings
import com.drivecode.app.model.ProviderKind

fun providerFor(settings: AppSettings): LlmProvider {
    val credential = settings.credential()
    return when (settings.provider) {
        ProviderKind.OPENAI -> OpenAiProvider(
            apiKey = credential.apiKey,
            baseUrl = credential.baseUrl,
            model = credential.model,
        )

        ProviderKind.GEMINI -> GeminiProvider(
            apiKey = credential.apiKey,
            baseUrl = credential.baseUrl,
            model = credential.model,
        )

        ProviderKind.ANTHROPIC -> AnthropicProvider(
            apiKey = credential.apiKey,
            baseUrl = credential.baseUrl,
            model = credential.model,
        )
    }
}
