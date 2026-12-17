package com.nexus.prm.data.roster

data class AiPromptOptions(
  val serviceBatch: String = "",
  val fcBatch: String = "",
  val examinationYear: String = "",
  val defaultCategory: String = "",
  val defaultOrganisation: String = "",
  val commonTags: String = "",
  val includePhotographs: Boolean = true,
  val includeExamRank: Boolean = false,
)

object RosterAiPromptGenerator {
  fun generatePrompt(options: AiPromptOptions): String = buildString {
    val svcBatch = options.serviceBatch.trim().ifEmpty { "None (leave blank if not in document)" }
    val fcBatch = options.fcBatch.trim().ifEmpty { "None (leave blank if not in document)" }
    val examYear = options.examinationYear.trim().ifEmpty { "None (leave blank if not in document)" }
    val category = options.defaultCategory.trim().ifEmpty { "None (leave blank if not in document)" }
    val organisation = options.defaultOrganisation.trim().ifEmpty { "None (leave blank if not in document)" }
    val commonTags = options.commonTags.trim().ifEmpty { "None (leave blank if not in document)" }

    appendLine("I am providing a professional directory that I want to import into my personal Android application called NexusOS.")
    appendLine()
    appendLine("Extract all individual contact records from the supplied document and generate a downloadable ZIP archive compatible with NexusOS Roster Import version 1.")
    appendLine()
    appendLine("Process every page of the document.")
    appendLine("Do not provide only a sample or partial extraction.")
    appendLine()
    appendLine("### Extraction requirements")
    appendLine()
    appendLine("Extract the following information wherever available:")
    appendLine("- Full name.")
    appendLine("- All mobile numbers.")
    appendLine("- All email addresses.")
    appendLine("- Service.")
    appendLine("- Service batch.")
    appendLine("- Cadre.")
    appendLine("- Designation.")
    appendLine("- Organisation.")
    appendLine("- Foundation Course batch.")
    appendLine("- Training group.")
    appendLine("- Category.")
    appendLine("- Relevant tags.")
    if (options.includeExamRank) {
      appendLine("- Examination rank.")
    }
    if (options.includePhotographs) {
      appendLine("- Individual profile photograph.")
    }
    appendLine()
    appendLine("Apply the following user-provided defaults only where the corresponding information is missing and applicable:")
    appendLine()
    appendLine("Service batch: $svcBatch")
    appendLine("Foundation Course batch: $fcBatch")
    if (options.includeExamRank) {
      appendLine("Examination year: $examYear")
    }
    appendLine("Category: $category")
    appendLine("Organisation: $organisation")
    appendLine("Common tags: $commonTags")
    appendLine()
    appendLine("Include photographs: ${if (options.includePhotographs) "YES" else "NO"}")
    appendLine("Include examination rank: ${if (options.includeExamRank) "YES" else "NO"}")
    appendLine()
    appendLine("Do not infer information that has not been supplied.")
    appendLine()
    appendLine("### Output JSON format")
    appendLine()
    appendLine("Create a file named roster.json using this structure:")
    appendLine()
    appendLine("{")
    appendLine("  \"version\": 1,")
    appendLine("  \"contacts\": [")
    appendLine("    {")
    appendLine("      \"name\": \"Example Officer\",")
    appendLine("      \"phones\": [\"9000000001\"],")
    appendLine("      \"emails\": [\"example@example.com\"],")
    appendLine("      \"service\": \"IAS\",")
    appendLine("      \"service_batch\": \"2026\",")
    appendLine("      \"cadre\": \"Bihar\",")
    appendLine("      \"fc_batch\": \"101st Foundation Course\",")
    appendLine("      \"designation\": \"Officer Trainee\",")
    appendLine("      \"organisation\": \"LBSNAA\",")
    appendLine("      \"category\": \"Fellow Officer\",")
    appendLine("      \"tags\": [\"LBSNAA\"],")
    appendLine("      \"training_group\": \"Group A\",")
    if (options.includeExamRank) {
      appendLine("      \"other_details\": \"UPSC 2025 Rank 143\",")
    } else {
      appendLine("      \"other_details\": \"\",")
    }
    if (options.includePhotographs) {
      appendLine("      \"photo_path\": \"photos/0001.jpeg\",")
    } else {
      appendLine("      \"photo_path\": null,")
    }
    appendLine("      \"source_page\": 1,")
    appendLine("      \"source_row\": 1")
    appendLine("    }")
    appendLine("  ]")
    appendLine("}")
    appendLine()
    appendLine("The JSON must be valid UTF-8.")
    appendLine()
    appendLine("### Data accuracy")
    appendLine()
    appendLine("- Preserve names as printed.")
    appendLine("- Preserve service abbreviations.")
    appendLine("- Store phone numbers as strings.")
    appendLine("- Preserve international country codes.")
    appendLine("- Do not invent missing phone numbers.")
    appendLine("- Do not invent missing email addresses.")
    appendLine("- Do not guess unclear digits.")
    appendLine("- Do not automatically prefix every number with +91.")
    appendLine("- Keep multiple phone numbers and emails as separate array items.")
    appendLine("- Do not confuse service batch with examination year.")
    appendLine("- Do not confuse Foundation Course batch with service batch.")
    appendLine("- Do not automatically combine different people with similar names.")
    appendLine("- Flag possible duplicates separately.")
    appendLine("- Include every identifiable person, even where optional information is missing.")
    if (options.includeExamRank) {
      appendLine("- Preserve examination rank exactly as printed.")
      appendLine("- Do not confuse serial number with examination rank.")
      appendLine()
      appendLine("Where rank information is requested and both the examination and examination year are known, store it in other_details.")
      appendLine("Example:")
      appendLine("UPSC 2025 Rank 143")
      appendLine("Do not invent ranks for missing, unavailable or unreadable values.")
    }
    if (options.includePhotographs) {
      appendLine()
      appendLine("### Photograph extraction")
      appendLine()
      appendLine("Extract photographs directly from the supplied document wherever possible.")
      appendLine("Do not generate replacement faces.")
      appendLine("Do not modify a person's facial appearance.")
      appendLine("Associate photographs with the correct person using the document layout and corresponding contact record.")
      appendLine("If a photograph is missing, use: \"photo_path\": null")
      appendLine("Do not shift the remaining photograph associations.")
      appendLine("If a photograph cannot be confidently matched, leave it unassigned and report the issue.")
      appendLine("Save photographs as JPEG, PNG or WebP files using unique relative paths (e.g. photos/0001.jpeg, photos/0002.png).")
    } else {
      appendLine()
      appendLine("Set \"photo_path\": null for all contacts and omit the photos/ folder.")
    }
    appendLine()
    appendLine("### Archive structure")
    appendLine()
    appendLine("NexusOS_Roster.zip")
    appendLine("├── roster.json")
    if (options.includePhotographs) {
      appendLine("└── photos/")
      appendLine("    ├── 0001.jpeg")
      appendLine("    └── 0002.png")
    }
    appendLine()
    appendLine("Place roster.json directly at the root of the ZIP archive.")
    appendLine("Do not place everything inside an additional parent directory.")
    appendLine("Do not password-protect the ZIP.")
    appendLine("Do not embed photographs as Base64 strings in the JSON.")
    appendLine()
    appendLine("### Validation")
    appendLine()
    appendLine("Before delivering the archive:")
    appendLine("- Verify that roster.json parses successfully.")
    appendLine("- Verify the total number of extracted contacts.")
    if (options.includePhotographs) {
      appendLine("- Verify that every non-null photograph reference exists.")
      appendLine("- Verify photograph associations against the source document.")
    }
    appendLine("- Check for duplicate phone numbers and email addresses.")
    appendLine("- Report missing information and ambiguous or unreadable entries.")
    appendLine("- Verify archive integrity.")
    appendLine()
    appendLine("Provide a separate extraction summary containing: total source pages, total contacts, total mobile numbers, total email addresses,")
    if (options.includePhotographs) append(" total photographs extracted, missing photographs,")
    if (options.includeExamRank) append(" ranks extracted,")
    appendLine(" potential duplicates, and records requiring manual verification.")
    appendLine()
    appendLine("Clearly state any limitations and provide the completed downloadable ZIP archive.")
  }
}
