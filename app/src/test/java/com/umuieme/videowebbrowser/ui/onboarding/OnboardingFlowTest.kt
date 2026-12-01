package com.umuieme.videowebbrowser.ui.onboarding

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class OnboardingFlowTest {

    @Test
    fun `starts on the mode step`() {
        assertEquals(OnboardingStep.Mode, OnboardingFlow.first)
    }

    @Test
    fun `next walks through all steps and ends with null`() {
        assertEquals(OnboardingStep.Theme, OnboardingFlow.next(OnboardingStep.Mode))
        assertEquals(OnboardingStep.Site, OnboardingFlow.next(OnboardingStep.Theme))
        assertNull(OnboardingFlow.next(OnboardingStep.Site))
    }

    @Test
    fun `back walks backwards and is null on the first step`() {
        assertEquals(OnboardingStep.Theme, OnboardingFlow.back(OnboardingStep.Site))
        assertEquals(OnboardingStep.Mode, OnboardingFlow.back(OnboardingStep.Theme))
        assertNull(OnboardingFlow.back(OnboardingStep.Mode))
    }

    @Test
    fun `position is one based and count is three`() {
        assertEquals(listOf(1, 2, 3), OnboardingStep.entries.map(OnboardingFlow::position))
        assertEquals(3, OnboardingFlow.count)
    }
}
