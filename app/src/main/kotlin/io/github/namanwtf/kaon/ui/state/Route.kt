package io.github.namanwtf.kaon.ui.state

/** Every screen of the settings app. Navigation is shallow: Home, then one level down, then (rarely) one more. */
enum class Route(val id: String) {
    HOME("home"),
    ONBOARDING("onboarding"),
    TYPING("typing"),
    GESTURES("gestures"),
    APPEARANCE("appearance"),
    LANGUAGES("languages"),
    VOICE("voice"),
    STATS("stats"),
    PRIVACY("privacy"),
    LEARNED_WORDS("learned_words"),
    UPDATES("updates"),
    ABOUT("about"),
    LICENCES("licences"),

    // new screens go at the end, so that the order of the routes above (and what depends on it) never changes
    BACKGROUND("background"),
    SEARCH("search"),
    THEMES("themes"),
    OWN_WORDS("own_words"),
    TRANSLATION("translation"),
    CUSTOM_LAYOUTS("custom_layouts"),
    WRITING_HELP("writing_help"),
    STICKERS("stickers");

    companion object {
        fun fromId(id: String): Route? = entries.firstOrNull { it.id == id }
    }
}

/** The back stack as an immutable value, so it can be an animation target and be saved as a list of ids. */
data class NavState(val stack: List<Route>) {
    init {
        require(stack.isNotEmpty()) { "the back stack is never empty" }
    }

    val top: Route get() = stack.last()
    val canPop: Boolean get() = stack.size > 1

    fun push(route: Route): NavState = if (route == top) this else NavState(stack + route)

    fun pop(): NavState = if (canPop) NavState(stack.dropLast(1)) else this

    /** Leaving the first-run onboarding: replaces it with Home when it was the root, otherwise just goes back. */
    fun finishOnboarding(): NavState =
        if (stack.size == 1 && top == Route.ONBOARDING) NavState(listOf(Route.HOME)) else pop()

    fun toIds(): List<String> = stack.map { it.id }

    companion object {
        /** First run opens the onboarding on its own; afterwards the app opens on Home. */
        fun initial(onboardingDone: Boolean): NavState =
            NavState(listOf(if (onboardingDone) Route.HOME else Route.ONBOARDING))

        /** Restores a saved stack, ignoring unknown ids (falls back to Home). */
        fun fromIds(ids: List<String>): NavState {
            val routes = ids.mapNotNull { Route.fromId(it) }
            return if (routes.isEmpty()) NavState(listOf(Route.HOME)) else NavState(routes)
        }
    }
}
