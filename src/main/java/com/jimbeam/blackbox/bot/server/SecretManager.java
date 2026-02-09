package com.jimbeam.blackbox.bot.server;

import com.jimbeam.blackbox.bot.server.objects.Secret;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public class SecretManager {
    private static final Map<UUID, Secret> secretRegistry = new ConcurrentHashMap<>();
    private UserManager userManager;

    public SecretManager(UserManager userManager) {
        this.userManager = userManager;
    }

    public Secret createSecret(UUID resourceId, Secret secret) {
        return secretRegistry.computeIfAbsent(resourceId, id -> secret);
    }

    public Secret getSecret(UUID resourceId) {
        return secretRegistry.get(resourceId);
    }
}
