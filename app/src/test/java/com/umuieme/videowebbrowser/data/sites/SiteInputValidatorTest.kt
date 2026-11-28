package com.umuieme.videowebbrowser.data.sites

import org.junit.Assert.assertEquals
import org.junit.Test

class SiteInputValidatorTest {

    private fun site(id: Long, url: String) = Site(id = id, name = "s$id", url = url, position = id.toInt(), createdAt = 0)

    private fun validate(name: String, url: String, existing: List<Site> = emptyList(), editingId: Long? = null) =
        SiteInputValidator.validate(name, url, existing, editingId)

    @Test
    fun `blank address`() {
        assertEquals(SiteInputResult.Invalid(SiteInputError.BLANK), validate("x", "   "))
    }

    @Test
    fun `word without a dot is invalid`() {
        assertEquals(SiteInputResult.Invalid(SiteInputError.INVALID), validate("", "youtube"))
    }

    @Test
    fun `ftp is an unsupported scheme`() {
        assertEquals(SiteInputResult.Invalid(SiteInputError.UNSUPPORTED_SCHEME), validate("", "ftp://example.com"))
    }

    @Test
    fun `bare host gets https and the default name`() {
        assertEquals(SiteInputResult.Valid("example.com", "https://example.com"), validate("", "example.com"))
    }

    @Test
    fun `default name drops www`() {
        assertEquals(SiteInputResult.Valid("example.com", "https://www.example.com"), validate("  ", "www.example.com"))
    }

    @Test
    fun `name is trimmed`() {
        assertEquals(SiteInputResult.Valid("My TV", "https://example.com"), validate("  My TV  ", "example.com"))
    }

    @Test
    fun `duplicate of another site is rejected`() {
        val existing = listOf(site(1, "https://example.com"))
        assertEquals(SiteInputResult.Invalid(SiteInputError.DUPLICATE), validate("", "example.com", existing))
    }

    @Test
    fun `trailing slash counts as the same address`() {
        val existing = listOf(site(1, "https://example.com/"))
        assertEquals(SiteInputResult.Invalid(SiteInputError.DUPLICATE), validate("", "https://example.com", existing))
    }

    @Test
    fun `different path is not a duplicate`() {
        val existing = listOf(site(1, "https://example.com"))
        assertEquals(SiteInputResult.Valid("example.com", "https://example.com/b"), validate("", "example.com/b", existing))
    }

    @Test
    fun `editing a site to its own address is fine`() {
        val existing = listOf(site(1, "https://example.com"))
        assertEquals(SiteInputResult.Valid("New", "https://example.com"), validate("New", "example.com", existing, editingId = 1))
    }

    @Test
    fun `editing a site to another sites address is a duplicate`() {
        val existing = listOf(site(1, "https://example.com"), site(2, "https://example.org"))
        assertEquals(
            SiteInputResult.Invalid(SiteInputError.DUPLICATE),
            validate("", "example.org", existing, editingId = 1),
        )
    }
}
