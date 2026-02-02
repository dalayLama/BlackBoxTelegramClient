package com.jimbeam.blackbox.bot.config;

import com.jimbeam.blackbox.bot.MyParserBot;
import com.example.bot.server.ResourceManager;
import com.example.bot.server.SecretManager;
import com.example.bot.server.UserManager;
import com.jimbeam.blackbox.bot.BlackBoxBotApplication;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.telegram.telegrambots.meta.TelegramBotsApi;
import org.telegram.telegrambots.meta.exceptions.TelegramApiException;
import org.telegram.telegrambots.meta.generics.BotSession;
import org.telegram.telegrambots.updatesreceivers.DefaultBotSession;

@Configuration
public class TelegramBotConfiguration {

    private Logger logger = LoggerFactory.getLogger(BlackBoxBotApplication.class);

    @Bean
    public UserManager getUserManger() {
        return new UserManager();
    }

    @Bean
    public SecretManager getSecretManager(UserManager userManager) {
        return new SecretManager(userManager);
    }

    @Bean
    public ResourceManager getResourceManager(UserManager userManager) {
        return new ResourceManager(userManager);
    }

    @Bean
    public MyParserBot getMyParserBot(UserManager userManager, ResourceManager resourceManager, SecretManager secretManager) {
        return new MyParserBot(userManager, secretManager, resourceManager);
    }

    @Bean
    public BotSession getBotSession(MyParserBot myParserBot ) throws TelegramApiException {
        logger.debug("Setting up the Telegram Bot");
        TelegramBotsApi botsApi = new TelegramBotsApi(DefaultBotSession.class);
        BotSession result =  botsApi.registerBot(myParserBot);
        logger.info("✅ Bot started successfully");
        return result;
    }
}
