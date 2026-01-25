package com.example.bot.server.objects;

import java.time.LocalDateTime;
import java.util.Objects;

public class User {
    private Long userId;
    private String name;
    private LocalDateTime dateRegistred;

    public User( Long id, String userName, LocalDateTime now) {
        this.userId = id;
        this.name = userName;
        this.dateRegistred = now;
    }

    public Long getUserId() {
        return userId;
    }

    public void setUserId(Long userId) {
        this.userId = userId;
    }

    public LocalDateTime getDateRegistred() {
        return dateRegistred;
    }

    public void setDateRegistred(LocalDateTime dateRegistred) {
        this.dateRegistred = dateRegistred;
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
        User user = (User) o;
        return Objects.equals(userId, user.userId) && Objects.equals(name, user.name) && Objects.equals(dateRegistred, user.dateRegistred);
    }

    @Override
    public int hashCode() {
        return Objects.hash(userId, name, dateRegistred);
    }

    @Override
    public String toString() {
        return "User{" +
                "userId=" + userId +
                ", name='" + name + '\'' +
                ", dateRegistred=" + dateRegistred +
                '}';
    }
}
