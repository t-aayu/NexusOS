package com.nexus.prm.data.export

import com.nexus.prm.data.PersonProfile
import java.util.Locale

object ContactNamingFormatter {
  val SUPPORTED_PLACEHOLDERS: List<String> = listOf(
    "{name}",
    "{service}",
    "{batch}",
    "{batch2}",
    "{cadre}",
    "{designation}",
    "{organisation}",
    "{category}",
  )

  private val PLACEHOLDER_REGEX = Regex("\\{[a-zA-Z0-9_]+\\}")
  private val FOUR_DIGIT_YEAR_REGEX = Regex("\\b(\\d{4})\\b")

  fun validateTemplate(template: String): String? {
    val trimmed = template.trim()
    if (trimmed.isEmpty()) return "Naming template must not be empty."
    if (!trimmed.contains("{name}")) return "Naming template must include the {name} placeholder."
    val found = PLACEHOLDER_REGEX.findAll(trimmed).map { it.value }.toList()
    val unsupported = found.filterNot { it in SUPPORTED_PLACEHOLDERS }.distinct()
    if (unsupported.isNotEmpty()) {
      return "Unsupported placeholder(s): ${unsupported.joinToString(", ")}"
    }
    return null
  }

  fun formatDisplayName(
    profile: PersonProfile,
    preset: ExportNamingPreset,
    customTemplate: String = preset.template,
  ): String {
    val template = if (preset == ExportNamingPreset.CUSTOM) customTemplate else preset.template
    val rawName = profile.name.trim()
    if (rawName.isEmpty()) return ""

    val rawService = profile.service.trim()
    // Avoid duplicating existing service / batch suffix already present in the contact name
    val effectiveService = if (rawService.isNotEmpty() && nameAlreadyContainsToken(rawName, rawService)) {
      ""
    } else {
      rawService
    }

    val rawBatch = profile.serviceBatch.trim()
    val effectiveBatch = if (rawBatch.isNotEmpty() && nameAlreadyContainsToken(rawName, rawBatch)) {
      ""
    } else {
      rawBatch
    }
    val rawBatch2 = extractTwoDigitBatch(rawBatch)
    val batch2 = if (effectiveBatch.isEmpty() || (rawBatch2.isNotEmpty() && nameAlreadyContainsToken(rawName, rawBatch2))) {
      ""
    } else {
      rawBatch2
    }
    val currentPosting = profile.currentPosting()
    val designation = currentPosting?.designation?.trim()?.takeIf { it.isNotEmpty() }
      ?: profile.designation.trim()
    val organisation = currentPosting?.organisation?.trim()?.takeIf { it.isNotEmpty() }
      ?: profile.organisation.trim()

    val replacements = mapOf(
      "{name}" to rawName,
      "{service}" to effectiveService,
      "{batch}" to effectiveBatch,
      "{batch2}" to batch2,
      "{cadre}" to profile.cadre.trim(),
      "{designation}" to designation,
      "{organisation}" to organisation,
      "{category}" to profile.categoryLabel().orEmpty().trim(),
    )

    var result = template
    for ((token, value) in replacements) {
      result = result.replace(token, value)
    }

    // Clean up separators and empty brackets iteratively
    result = cleanBracketsAndSeparators(result)
    return result.ifBlank { rawName }
  }

  private fun nameAlreadyContainsToken(name: String, token: String): Boolean {
    val escaped = Regex.escape(token)
    val pattern = Regex("(?:^|[\\s(\\[\\-/·,])$escaped(?:$|[\\s)\\]\\-/·,])", RegexOption.IGNORE_CASE)
    return pattern.containsMatchIn(name.trim())
  }

  private fun extractTwoDigitBatch(batch: String): String {
    if (batch.isEmpty()) return ""
    val match = FOUR_DIGIT_YEAR_REGEX.find(batch)
    if (match != null) {
      return match.groupValues[1].takeLast(2)
    }
    val digits = batch.filter { it.isDigit() }
    return if (digits.length >= 2) digits.takeLast(2) else digits
  }

  private fun cleanBracketsAndSeparators(input: String): String {
    var text = input
    // Normalize repeated whitespace
    text = text.replace(Regex("\\s+"), " ").trim()

    // Clean inside parentheses: remove leading/trailing separators and collapse double separators
    text = Regex("\\(([^()]*)\\)").replace(text) { m ->
      val inner = m.groupValues[1]
        .replace(Regex("\\s+"), " ")
        .replace(Regex("^[-·,/;:\\s]+"), "")
        .replace(Regex("[-·,/;:\\s]+$"), "")
        .replace(Regex("([-·,/;:])\\s*[-·,/;:\\s]+"), "$1 ")
        .replace(Regex("\\s+"), " ")
        .trim()
      if (inner.isEmpty()) "" else "($inner)"
    }

    // Clean inside square brackets similarly
    text = Regex("\\[([^\\[\\]]*)\\]").replace(text) { m ->
      val inner = m.groupValues[1]
        .replace(Regex("\\s+"), " ")
        .replace(Regex("^[-·,/;:\\s]+"), "")
        .replace(Regex("[-·,/;:\\s]+$"), "")
        .trim()
      if (inner.isEmpty()) "" else "[$inner]"
    }

    // Remove dangling separators at ends and collapse spaces
    text = text
      .replace(Regex("\\s+"), " ")
      .replace(Regex("^[-·,/;:\\s]+"), "")
      .replace(Regex("[-·,/;:\\s]+$"), "")
      .replace(Regex("\\s+([)\\]])"), "$1")
      .replace(Regex("([(\\[])\\s+"), "$1")
      .replace(Regex("\\s+"), " ")
      .trim()

    return text
  }
}
