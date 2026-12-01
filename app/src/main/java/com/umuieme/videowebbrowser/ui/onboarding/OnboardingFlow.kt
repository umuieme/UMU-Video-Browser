package com.umuieme.videowebbrowser.ui.onboarding

/** The three first-run steps, in order. */
enum class OnboardingStep { Mode, Theme, Site }

/** Moving through the onboarding steps. Pure Kotlin. The choices themselves are saved settings. */
object OnboardingFlow {

    val first: OnboardingStep = OnboardingStep.Mode

    /** The step after [step], or null on the last one (the last step finishes onboarding). */
    fun next(step: OnboardingStep): OnboardingStep? = OnboardingStep.entries.getOrNull(step.ordinal + 1)

    /** The step before [step], or null on the first one (Back then leaves the app). */
    fun back(step: OnboardingStep): OnboardingStep? = OnboardingStep.entries.getOrNull(step.ordinal - 1)

    /** 1-based position, for "Step 1 of 3". */
    fun position(step: OnboardingStep): Int = step.ordinal + 1

    val count: Int get() = OnboardingStep.entries.size
}
