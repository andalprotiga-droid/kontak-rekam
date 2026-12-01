package com.example.model

/**
 * Represents a single deduplicated contact entry with one or more phone numbers.
 */
data class Contact(
  val id: Long,
  val name: String,
  val phoneNumbers: List<String>,
)
