package com.example.bot.server.objects;

import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.util.Objects;
import java.util.UUID;

public class Secret {
    private UUID id;
    private UUID resourceId;
    private String payload;
    private Integer version = null;
    private OffsetDateTime createdAt = null;

    public Secret(UUID id, UUID resourceId, String payload) {
        this.id = id;
        this.resourceId = resourceId;
        this.payload = payload;
        this.version = 0;
        this.createdAt = OffsetDateTime.now();
    }

    public UUID getId() {
        return id;
    }

    public void setId(UUID id) {
        this.id = id;
    }

    public UUID getResourceId() {
        return resourceId;
    }

    public void setResourceId(UUID resourceId) {
        this.resourceId = resourceId;
    }

    public String getPayload() {
        return payload;
    }

    public void setPayload(String payload) {
        this.payload = payload;
    }

    public Integer getVersion() {
        return version;
    }

    public void setVersion(Integer version) {
        this.version = version;
    }

    public OffsetDateTime getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(OffsetDateTime createdAt) {
        this.createdAt = createdAt;
    }

    @Override
    public boolean equals(Object o) {
        if (o == null || getClass() != o.getClass()) return false;
        Secret secret = (Secret) o;
        return Objects.equals(id, secret.id) && Objects.equals(resourceId, secret.resourceId) && Objects.equals(payload, secret.payload) && Objects.equals(version, secret.version) && Objects.equals(createdAt, secret.createdAt);
    }

    @Override
    public int hashCode() {
        return Objects.hash(id, resourceId, payload, version, createdAt);
    }

    @Override
    public String toString() {
        return "Secret{" +
                "id=" + id +
                ", resourceId=" + resourceId +
                ", payload='" + payload + '\'' +
                ", version=" + version +
                ", createdAt=" + createdAt +
                '}';
    }
}
