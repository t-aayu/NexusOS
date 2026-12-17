package com.nexus.prm.data.export

import com.nexus.prm.data.PersonProfile
import com.nexus.prm.data.roster.RosterImportEngine
import java.util.Locale

object AndroidNotesFormatter {
  private const val SECTION_HEADER = "NexusOS"

  data class PartitionedOtherDetails(
    val foundationCourseLines: List<String>,
    val upscRankLines: List<String>,
    val generalOtherLines: List<String>,
  )

  fun partitionOtherDetails(profile: PersonProfile): PartitionedOtherDetails {
    val migrated = profile.migrateLegacyTrainingFieldsToOtherDetails()
    val fcLines = mutableListOf<String>()
    val rankLines = mutableListOf<String>()
    val generalLines = mutableListOf<String>()

    for (line in RosterImportEngine.splitOtherDetailsLines(migrated.otherDetails)) {
      val lower = line.lowercase(Locale.ROOT)
      when {
        lower.startsWith("foundation course batch:") ||
          lower.startsWith("foundation course:") ||
          lower.startsWith("training group:") -> fcLines += line
        RosterImportEngine.parseUpscRankLine(line) != null -> rankLines += line
        else -> generalLines += line
      }
    }
    return PartitionedOtherDetails(
      foundationCourseLines = fcLines,
      upscRankLines = rankLines,
      generalOtherLines = generalLines,
    )
  }

  /**
   * Builds the clean, readable NexusOS-managed Notes section containing ONLY explicitly selected fields.
   * Returns null if no selected fields produce any content (never writes blank labels or empty sections).
   */
  fun buildNexusNotesSection(
    profile: PersonProfile,
    selection: ExportFieldSelection,
  ): String? {
    val lines = mutableListOf<String>()
    val partitioned = partitionOtherDetails(profile)

    if (selection.includeService && profile.service.isNotBlank()) {
      lines += "Service: ${profile.service.trim()}"
    }
    if (selection.includeServiceBatch && profile.serviceBatch.isNotBlank()) {
      lines += "Service Batch: ${profile.serviceBatch.trim()}"
    }
    if (selection.includeCadre && profile.cadre.isNotBlank()) {
      lines += "Cadre: ${profile.cadre.trim()}"
    }
    if (selection.includeFoundationCourse && partitioned.foundationCourseLines.isNotEmpty()) {
      for (fcLine in partitioned.foundationCourseLines) {
        val cleaned = fcLine
          .replaceFirst(Regex("^Foundation Course batch:\\s*", RegexOption.IGNORE_CASE), "Foundation Course: ")
        lines += cleaned
      }
    }
    if (selection.includeUpscRank && partitioned.upscRankLines.isNotEmpty()) {
      lines += partitioned.upscRankLines
    }
    if (selection.includeCategory) {
      profile.categoryLabel()?.takeIf { it.isNotBlank() }?.let { cat ->
        lines += "Category: $cat"
      }
    }
    if (selection.includeTags && profile.tags.isNotEmpty()) {
      val cleanedTags = profile.tags.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
      if (cleanedTags.isNotEmpty()) {
        lines += "Tags: ${cleanedTags.joinToString(", ")}"
      }
    }
    if (selection.includeOtherDetails && partitioned.generalOtherLines.isNotEmpty()) {
      lines += partitioned.generalOtherLines
    }
    if (selection.includePersonalNotes && profile.whereWeMet.isNotBlank()) {
      lines += "Where we met: ${profile.whereWeMet.trim()}"
    }
    if (selection.includeIntroducedBy && profile.introductions.isNotEmpty()) {
      val introNames = profile.introductions
        .map { it.introducerName.trim() }
        .filter { it.isNotEmpty() }
        .distinct()
      if (introNames.isNotEmpty()) {
        lines += "Introduced by: ${introNames.joinToString(", ")}"
      }
    }
    if (selection.includePostingHistory && profile.postings.isNotEmpty()) {
      val postingLines = profile.postings.mapNotNull { p ->
        val summary = listOf(p.designation.trim(), p.organisation.trim(), p.location.trim())
          .filter { it.isNotEmpty() }
          .joinToString(", ")
        summary.takeIf { it.isNotEmpty() }?.let { "Posting: $it" }
      }
      lines += postingLines
    }

    if (lines.isEmpty()) return null
    val deduped = mutableListOf<String>()
    val seen = hashSetOf<String>()
    for (line in lines) {
      val norm = RosterImportEngine.normalizeOtherDetailsLine(line)
      if (seen.add(norm)) deduped += line
    }
    return (listOf(SECTION_HEADER) + deduped).joinToString("\n")
  }

  data class NotesSplit(
    val userNotesBefore: String,
    val existingNexusSection: String?,
    val userNotesAfter: String,
  )

  /**
   * Locates an existing NexusOS-managed section inside an Android Contact's Notes field
   * while preserving all surrounding personal notes.
   */
  fun splitExistingNotes(existingNotes: String): NotesSplit {
    val normalized = existingNotes.replace("\r\n", "\n").replace('\r', '\n')
    if (normalized.isBlank()) return NotesSplit("", null, "")

    val lines = normalized.split('\n')
    val headerIdx = lines.indexOfFirst { it.trim() == SECTION_HEADER }
    if (headerIdx < 0) {
      return NotesSplit(normalized.trimEnd(), null, "")
    }

    // The NexusOS section runs from headerIdx until the first blank line (or end of notes).
    var endIdx = headerIdx + 1
    while (endIdx < lines.size && lines[endIdx].isNotBlank()) {
      endIdx++
    }

    val before = lines.subList(0, headerIdx).joinToString("\n").trimEnd()
    val section = lines.subList(headerIdx, endIdx).joinToString("\n").trim()
    val after = if (endIdx < lines.size) {
      lines.subList(endIdx, lines.size).joinToString("\n").trim()
    } else {
      ""
    }
    return NotesSplit(before, section, after)
  }

  enum class NotesMergeStatus {
    NO_CHANGE,
    APPEND_NEW_SECTION,
    UPDATE_UNMODIFIED_SECTION,
    CONFLICT_MANUALLY_EDITED,
  }

  data class NotesMergeAnalysis(
    val status: NotesMergeStatus,
    val existingSection: String?,
    val mergedNotes: String,
  )

  fun analyzeNotesMerge(
    existingNotes: String,
    incomingNexusSection: String?,
    lastExportedSection: String?,
  ): NotesMergeAnalysis {
    if (incomingNexusSection.isNullOrBlank()) {
      return NotesMergeAnalysis(NotesMergeStatus.NO_CHANGE, splitExistingNotes(existingNotes).existingNexusSection, existingNotes)
    }

    val split = splitExistingNotes(existingNotes)
    val existingSection = split.existingNexusSection

    if (existingSection == null) {
      val merged = buildCombinedNotes(split.userNotesBefore, incomingNexusSection, split.userNotesAfter)
      return NotesMergeAnalysis(NotesMergeStatus.APPEND_NEW_SECTION, null, merged)
    }

    if (normalizeSection(existingSection) == normalizeSection(incomingNexusSection)) {
      return NotesMergeAnalysis(NotesMergeStatus.NO_CHANGE, existingSection, existingNotes)
    }

    val matchesLastExported = lastExportedSection != null &&
      normalizeSection(existingSection) == normalizeSection(lastExportedSection)
    val merged = buildCombinedNotes(split.userNotesBefore, incomingNexusSection, split.userNotesAfter)

    return if (matchesLastExported) {
      NotesMergeAnalysis(NotesMergeStatus.UPDATE_UNMODIFIED_SECTION, existingSection, merged)
    } else {
      NotesMergeAnalysis(NotesMergeStatus.CONFLICT_MANUALLY_EDITED, existingSection, merged)
    }
  }

  private fun normalizeSection(section: String): String =
    section.replace("\r\n", "\n")
      .replace('\r', '\n')
      .split('\n')
      .map { RosterImportEngine.normalizeOtherDetailsLine(it) }
      .filter { it.isNotEmpty() }
      .joinToString("\n")

  private fun buildCombinedNotes(before: String, nexusSection: String, after: String): String {
    val parts = listOf(before.trim(), nexusSection.trim(), after.trim()).filter { it.isNotEmpty() }
    return parts.joinToString("\n\n")
  }
}
