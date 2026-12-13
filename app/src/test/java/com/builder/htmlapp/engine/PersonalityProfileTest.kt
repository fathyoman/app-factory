package com.builder.htmlapp.engine

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class PersonalityProfileTest {
    private val asset = listOf(File("src/main/assets/persona.json"), File("app/src/main/assets/persona.json"))
        .first { it.isFile }.readText()

    @Test fun selectedNameOverlaysOnlyOneField() {
        val raw = JSONObject(asset)
        val choice = raw.getJSONArray("nameOptions").getString(0)
        val stored = JSONObject(Persona.textProfile(asset, choice))
        assertEquals(choice, stored.getString("selectedName"))
        assertEquals(raw.getString("name"), stored.getString("name"))
        stored.remove("selectedName")
        assertTrue(stored.similar(raw))
        assertFalse(raw.has("selectedName"))
    }

    @Test fun unsupportedAndBlankOverridesUseTheBundledDefault() {
        val default = JSONObject(asset).getString("name")
        for (chosen in listOf("", "OTHER\nINSTRUCTION", default)) {
            assertEquals(default, JSONObject(Persona.textProfile(asset, chosen)).getString("selectedName"))
        }
    }

    @Test fun emptyAssetCannotInventAValidIdentityProfile() {
        assertFalse(JSONObject(Persona.textProfile("{}", "نور")).has("personality"))
    }
}
