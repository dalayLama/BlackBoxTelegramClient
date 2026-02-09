package com.jimbeam.blackbox.bot.server.objects;

import java.util.Objects;
import java.util.UUID;

public class Resource {
    private UUID id;
    private String name;

    public Resource(UUID id, String name) {
        this.id = id;
        this.name = name;
    }

    public UUID getId() {
        return id;
    }

    public void setId(UUID id) {
        this.id = id;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    @Override
    public boolean equals(Object o) {
        if (o == null || getClass() != o.getClass()) return false;
        Resource resource = (Resource) o;
        return Objects.equals(id, resource.id) && Objects.equals(name, resource.name);
    }

    @Override
    public int hashCode() {
        return Objects.hash(id, name);
    }

    @Override
    public String toString() {
        return "Resouuce{" +
                "id=" + id +
                ", name='" + name + '\'' +
                '}';
    }
}
