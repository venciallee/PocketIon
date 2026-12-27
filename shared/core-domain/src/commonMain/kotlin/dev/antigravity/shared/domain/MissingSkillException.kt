package dev.antigravity.shared.domain

import dev.antigravity.shared.model.MissingSkill

/** The computer doesn't know a skill of the message any more, so the message was not sent. Sending again won't help. */
internal class MissingSkillException(name: String) : Exception(MissingSkill.reason(name))
