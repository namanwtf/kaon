package io.github.namanwtf.kaon.writing

import io.github.namanwtf.kaon.writing.WritingEngine.Generation

/** A stand-in for the model: answers what [answer] says for each prompt, and records what it was asked. */
class FakeWritingEngine(
    var available: Boolean = true,
    var answer: (WritingPrompt.Prompt) -> Generation = { Generation.Text("A better text.", 10, 3) },
) : WritingEngine {
    val prompts = ArrayList<WritingPrompt.Prompt>()
    val budgets = ArrayList<Int>()
    var cancels = 0
    var resets = 0
    var closed = 0

    override fun available() = available
    override fun countTokens(text: String) = text.split(' ').size
    override fun generate(prompt: WritingPrompt.Prompt, maxTokens: Int): Generation {
        prompts += prompt
        budgets += maxTokens
        return answer(prompt)
    }
    override fun reset() { resets++ }
    override fun cancel() { cancels++ }
    override fun close() { closed++ }
}
