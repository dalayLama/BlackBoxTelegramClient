package com.example.bot;

import com.example.bot.server.ResourceManager;
import com.example.bot.server.SecretManager;
import com.example.bot.server.UserManager;
import com.jimbeam.blackbox.bot.MyParserBot;
import org.telegram.telegrambots.meta.TelegramBotsApi;
import org.telegram.telegrambots.updatesreceivers.DefaultBotSession;

public class Main {
    private static UserManager userManager = new UserManager();
    private static SecretManager secretManager = new SecretManager(userManager);
    private static ResourceManager resourceManager = new ResourceManager(userManager);
    public static void main(String[] args) throws Exception {
        TelegramBotsApi botsApi = new TelegramBotsApi(DefaultBotSession.class);
        botsApi.registerBot(new MyParserBot(userManager, secretManager, resourceManager));
        System.out.println("✅ Bot started successfully");
    }
}
