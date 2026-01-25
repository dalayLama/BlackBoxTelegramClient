package com.example.bot.server;

import com.example.bot.server.exceptions.UserNotFoundException;
import com.example.bot.server.objects.User;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public class UserManager {
    private static final Map<Long, User> userRegistry = new ConcurrentHashMap<>();

    public User getUser(Long userId) throws UserNotFoundException {
        if (!userRegistry.containsKey(userId)) {
            throw new UserNotFoundException("User %d is not registred".formatted(userId));
        }
        return userRegistry.get(userId);
    }

    public User getUser(User user) throws UserNotFoundException {
        return userRegistry.computeIfAbsent(user.getUserId(), (id) -> user);
    }


    public User createUser(User user) {
        return userRegistry.computeIfAbsent(user.getUserId(), (id) -> user);
    }
}
