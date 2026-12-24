package com.tasker.dto.response;

import com.tasker.model.ProviderSkill;

import java.util.UUID;

/** A service that a provider wants to offer, for the admin. No contact details or password data. */
public record UnverifiedSkillResponse(
        UUID id, UUID providerId, String providerName, String serviceName, Integer experienceYears, boolean verified) {

    public static UnverifiedSkillResponse fromEntity(ProviderSkill skill) {
        return new UnverifiedSkillResponse(skill.getId(), skill.getProvider().getId(), skill.getProvider().getFullName(),
                skill.getCategory().getName(), skill.getExperienceYears(), Boolean.TRUE.equals(skill.getVerified()));
    }
}
