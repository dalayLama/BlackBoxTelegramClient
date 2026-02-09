package com.jimbeam.blackbox.bot.server;

import com.jimbeam.blackbox.bot.server.objects.Resource;
import com.jimbeam.blackbox.bot.server.objects.Secret;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public class ResourceManager {
    private static final Map<Long, List<Resource>> userResourceRegistry = new ConcurrentHashMap<>();
    private static final Map<UUID, Secret> resourceSecretRegistry = new ConcurrentHashMap<>();
    private UserManager userManager;

    public ResourceManager(UserManager userManager) {
        this.userManager = userManager;
    }

    public Resource createResource(Long userId, Resource resource) {
        userResourceRegistry
                .computeIfAbsent(userId, k -> new ArrayList<>())
                .add(resource);

        return resource;
    }

    public List<Resource> getResources(Long userId) {
        return userResourceRegistry.get(userId);
    }

    public Secret saveSecret(UUID resourceId, Secret secret) {
        return resourceSecretRegistry.put(resourceId, secret);
    }

    public Secret getSecret(UUID resourceId) {
        return resourceSecretRegistry.get((resourceId));
    }

}
