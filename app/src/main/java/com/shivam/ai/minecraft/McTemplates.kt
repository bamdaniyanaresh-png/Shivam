package com.shivam.ai.minecraft

import com.google.gson.GsonBuilder
import com.google.gson.JsonArray
import com.google.gson.JsonObject

enum class TemplateType(val label: String, val folder: String, val ext: String, val usesFormat: Boolean) {
    ENTITY("Entity", "entities", "json", true),
    ITEM("Item", "items", "json", true),
    BLOCK("Block", "blocks", "json", true),
    RECIPE("Recipe", "recipes", "json", true),
    LOOT("Loot table", "loot_tables", "json", false),
    FUNCTION("Function", "functions", "mcfunction", false),
    SPAWN("Spawn rule", "spawn_rules", "json", false)
}

data class Template(val relPath: String, val content: String, val note: String)

/**
 * Behavior-pack starter files. Schemas change between Minecraft versions, so the format_version is taken from YOU
 * (the UI pre-fills the pack's min_engine_version) and every result carries a "verify" note. These are starting
 * points, not guaranteed-valid for every game version.
 */
object McTemplates {
    private val gson = GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create()
    private val NAME = Regex("^[a-z0-9_]{1,32}$")
    private val FMT = Regex("^\\d+\\.\\d+\\.\\d+$")

    private fun o(vararg p: Pair<String, Any>): JsonObject = JsonObject().also { j ->
        p.forEach { (k, v) ->
            when (v) {
                is String -> j.addProperty(k, v); is Number -> j.addProperty(k, v); is Boolean -> j.addProperty(k, v)
                is JsonObject -> j.add(k, v); is JsonArray -> j.add(k, v)
                else -> error("bad template value")
            }
        }
    }
    private fun a(vararg v: Any): JsonArray = JsonArray().also { arr ->
        v.forEach { x -> when (x) { is String -> arr.add(x); is Number -> arr.add(x); is JsonObject -> arr.add(x); else -> error("bad") } }
    }

    fun generate(t: TemplateType, ns: String, name: String, fmt: String): Template {
        require(NAME.matches(ns)) { "Namespace must be lowercase letters/digits/_ (max 32)" }
        require(NAME.matches(name)) { "Name must be lowercase letters/digits/_ (max 32)" }
        if (t.usesFormat) require(FMT.matches(fmt)) { "format_version must look like 1.21.0" }
        val id = "$ns:$name"
        val rel = "${t.folder}/$name.${t.ext}"
        val verify = "Starter template. Fields differ between Minecraft versions: check the Creator docs for format_version $fmt, then run Validate."
        val json: JsonObject? = when (t) {
            TemplateType.ENTITY -> o("format_version" to fmt, "minecraft:entity" to o(
                "description" to o("identifier" to id, "is_spawnable" to true, "is_summonable" to true),
                "components" to o("minecraft:type_family" to o("family" to a(name)), "minecraft:health" to o("value" to 10, "max" to 10),
                    "minecraft:collision_box" to o("width" to 0.6, "height" to 1.8), "minecraft:physics" to o())))
            TemplateType.ITEM -> o("format_version" to fmt, "minecraft:item" to o(
                "description" to o("identifier" to id, "menu_category" to o("category" to "items")),
                "components" to o("minecraft:max_stack_size" to 64)))
            TemplateType.BLOCK -> o("format_version" to fmt, "minecraft:block" to o(
                "description" to o("identifier" to id, "menu_category" to o("category" to "construction")),
                "components" to o("minecraft:destructible_by_mining" to o("seconds_to_destroy" to 2.0))))
            TemplateType.RECIPE -> o("format_version" to fmt, "minecraft:recipe_shaped" to o(
                "description" to o("identifier" to id), "tags" to a("crafting_table"), "pattern" to a("AA", "AA"),
                "key" to o("A" to o("item" to "minecraft:stick")), "result" to o("item" to "minecraft:diamond")))
            TemplateType.LOOT -> o("pools" to a(o("rolls" to 1, "entries" to a(o("type" to "item", "name" to "minecraft:diamond", "weight" to 1)))))
            TemplateType.SPAWN -> o("format_version" to "1.8.0", "minecraft:spawn_rules" to o(
                "description" to o("identifier" to id, "population_control" to "animal"),
                "conditions" to a(o("minecraft:spawns_on_surface" to o(), "minecraft:brightness_filter" to o("min" to 7, "max" to 15, "adjust_for_weather" to false),
                    "minecraft:weight" to o("default" to 10), "minecraft:herd" to o("min_size" to 1, "max_size" to 2),
                    "minecraft:biome_filter" to o("test" to "has_biome_tag", "operator" to "==", "value" to "animal")))))
            TemplateType.FUNCTION -> null
        }
        val content = json?.let { gson.toJson(it) } ?: "# $id\nsay Hello from Shivam\n"
        val extra = when (t) {
            TemplateType.ITEM -> " Items also need an icon registered in the resource pack (textures/item_texture.json)."
            TemplateType.BLOCK -> " Blocks also need a texture entry in the resource pack (textures/terrain_texture.json / blocks.json)."
            TemplateType.ENTITY -> " A visible entity also needs a client entity file, geometry and texture in the resource pack."
            else -> ""
        }
        return Template(rel, content, verify + extra)
    }
}
