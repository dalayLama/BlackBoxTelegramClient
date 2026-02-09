package com.jimbeam.blackbox.bot.server;

import com.jimbeam.blackbox.bot.server.exceptions.UserNotFoundException;
import com.jimbeam.blackbox.bot.server.objects.User;
import com.jimbeam.blackbox.server.restclient.AuthApiClient;


import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;



public class UserManager {

    private AuthApiClient authApiClient;

    public UserManager(AuthApiClient authApiClient) {
        this.authApiClient = authApiClient;
    }

    private static final Map<Long, User> userRegistry = new ConcurrentHashMap<>();


    public User getUser(User user) throws UserNotFoundException {
        return userRegistry.computeIfAbsent(user.getUserId(), (id) -> user);
    }


    public User createUser(User user) {
        return userRegistry.computeIfAbsent(user.getUserId(), (id) -> user);
    }
}
