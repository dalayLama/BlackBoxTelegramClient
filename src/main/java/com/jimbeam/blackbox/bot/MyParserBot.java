package com.jimbeam.blackbox.bot;

import com.example.bot.server.ResourceManager;
import com.example.bot.server.SecretManager;
import com.example.bot.server.UserManager;
import com.example.bot.server.objects.Resource;
import com.example.bot.server.objects.Secret;
import com.example.bot.server.objects.User;
import org.springframework.beans.factory.annotation.Value;
import org.telegram.telegrambots.bots.TelegramLongPollingBot;
import org.telegram.telegrambots.meta.api.methods.send.SendMessage;
import org.telegram.telegrambots.meta.api.objects.Update;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.ReplyKeyboardMarkup;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.ReplyKeyboardRemove;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.buttons.KeyboardRow;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public class MyParserBot extends TelegramLongPollingBot {

    @Value("${telegram.key}")
    private String telegramKey;

    private final UserManager userManager;
    private final ResourceManager resourceManager;


    @SuppressWarnings("unused")
    private final SecretManager secretManager;

    public MyParserBot(UserManager userManager, SecretManager secretManager, ResourceManager resourceManager) {
        this.userManager = userManager;
        this.secretManager = secretManager;
        this.resourceManager = resourceManager;
    }

    // ====== BUTTON TEXTS ======
    private static final String BTN_START = "/start";
    private static final String BTN_CLEAR = "clear";

    private static final String BTN_SIGN_IN = "Sign In";
    private static final String BTN_SIGN_UP = "Sign Up";

    private static final String BTN_CREATE_RESOURCE = "Create Resource";
    private static final String BTN_GET_ALL = "Get All Resources";

    private static final String BTN_NEXT = "Далее";
    private static final String BTN_CANCEL = "Отмена";

    private static final String NO_RESOURCES = "No resources";

    private enum FlowState {
        NONE,
        WAIT_RESOURCE_NAME,
        WAIT_RESOURCE_LOGIN,
        WAIT_RESOURCE_PASSWORD
    }

    private static final class DraftResource {
        private String name;
        private String login;
        private String password;
    }

    private final Map<Long, FlowState> states = new ConcurrentHashMap<>();
    private final Map<Long, DraftResource> drafts = new ConcurrentHashMap<>();

    @Override
    public void onUpdateReceived(Update update) {
        if (update == null || !update.hasMessage() || !update.getMessage().hasText()) {
            return;
        }

        final String text = update.getMessage().getText().trim();
        final long chatId = update.getMessage().getChatId();
        final long userId = update.getMessage().getFrom().getId();

        // 1) Global commands first
        if (equalsIgnoreCase(text, BTN_CLEAR)) {
            handleClear(chatId, userId);
            return;
        }

        if (equalsIgnoreCase(text, BTN_CANCEL)) {
            handleCancel(chatId, userId);
            return;
        }

        // 2) Flow handling (create resource wizard)
        FlowState state = states.getOrDefault(userId, FlowState.NONE);
        if (state != FlowState.NONE) {
            handleCreateResourceFlow(state, text, chatId, userId);
            return;
        }

        // 3) Resource button click (user taps a resource name)
        if (isResourceButton(userId, text)) {
            handleResourceClick(chatId, userId, text);
            return;
        }

        // 4) Regular commands/menu buttons
        handleCommand(text, chatId, userId, update);
    }

    private void handleCommand(String text, long chatId, long userId, Update update) {
        switch (text) {
            case BTN_START -> {
                send(chatId, "Hello! Do we know each other?", registerKeyboard());
            }
            case BTN_SIGN_UP -> {
                User user = buildUser(update);
                User registered = userManager.createUser(user);

                send(chatId,
                        "Hello, %s! You registered at %s"
                                .formatted(registered.getName(), registered.getDateRegistred()),
                        mainMenuKeyboard());
            }
            case BTN_SIGN_IN -> {
                User user = buildUser(update);
                User registered = userManager.getUser(user);

                send(chatId,
                        "Hello, %s! You registered at %s"
                                .formatted(registered.getName(), registered.getDateRegistred()),
                        mainMenuKeyboard());
            }
            case BTN_CREATE_RESOURCE -> startCreateResourceFlow(chatId, userId);
            case BTN_GET_ALL -> send(chatId, "There is the list of all resources:", allResourcesKeyboard(userId));
            default -> send(chatId, "Не понял команду. Выбери пункт меню.", mainMenuKeyboard());
        }
    }

    private static User buildUser(Update update) {
        long userId = update.getMessage().getFrom().getId();
        String name = update.getMessage().getFrom().getFirstName();
        return new User(userId, name, LocalDateTime.now());
    }

    // ====== GLOBAL ACTIONS ======
    private void handleClear(long chatId, long userId) {
        resetFlow(userId);

        // убираем клавиатуру
        SendMessage m1 = new SendMessage(String.valueOf(chatId), "Ок. Сбросил всё ✅");
        m1.setReplyMarkup(new ReplyKeyboardRemove(true));
        safeExecute(m1);

        // показываем только /start
        send(chatId, "Нажми /start чтобы начать заново.", startOnlyKeyboard());
    }

    private void handleCancel(long chatId, long userId) {
        resetFlow(userId);
        send(chatId, "Ок, отменил. Главное меню:", mainMenuKeyboard());
    }

    // ====== CREATE RESOURCE FLOW ======
    private void startCreateResourceFlow(long chatId, long userId) {
        states.put(userId, FlowState.WAIT_RESOURCE_NAME);
        drafts.put(userId, new DraftResource());

        send(chatId, "Дайте имя ресурсу:", cancelOnlyKeyboard());
    }

    private void handleCreateResourceFlow(FlowState state, String text, long chatId, long userId) {
        DraftResource draft = drafts.computeIfAbsent(userId, id -> new DraftResource());

        switch (state) {
            case WAIT_RESOURCE_NAME -> handleResourceNameStep(text, chatId, userId, draft);
            case WAIT_RESOURCE_LOGIN -> handleResourceLoginStep(text, chatId, userId, draft);
            case WAIT_RESOURCE_PASSWORD -> handleResourcePasswordStep(text, chatId, userId, draft);
            default -> {
                // safety fallback
                resetFlow(userId);
                send(chatId, "Что-то пошло не так. Я сбросил шаги и вернул в меню.", mainMenuKeyboard());
            }
        }
    }

    private void handleResourceNameStep(String text, long chatId, long userId, DraftResource draft) {
        if (equalsIgnoreCase(text, BTN_NEXT)) {
            send(chatId, "Сначала введи имя ресурса текстом 🙂", cancelOnlyKeyboard());
            return;
        }

        draft.name = text;
        states.put(userId, FlowState.WAIT_RESOURCE_LOGIN);

        send(chatId,
                "Имя сохранено: %s%nТеперь введи логин к ресурсу:".formatted(draft.name),
                nextKeyboard());
    }

    private void handleResourceLoginStep(String text, long chatId, long userId, DraftResource draft) {
        if (!equalsIgnoreCase(text, BTN_NEXT)) {
            draft.login = text;
            send(chatId, "Логин сохранён ✅\nНажми «Далее», чтобы перейти к паролю.", nextKeyboard());
            return;
        }

        // нажали "Далее" -> просим пароль
        states.put(userId, FlowState.WAIT_RESOURCE_PASSWORD);
        send(chatId, "Введи пароль к ресурсу:", nextKeyboard());
    }

    private void handleResourcePasswordStep(String text, long chatId, long userId, DraftResource draft) {
        if (equalsIgnoreCase(text, BTN_NEXT)) {
            send(chatId, "Сначала введи пароль текстом 🙂", nextKeyboard());
            return;
        }

        draft.password = text;

        saveResource(userId, draft);
        resetFlow(userId);

        send(chatId, "Готово! Ресурс создан ✅\nВозвращаю в главное меню.", mainMenuKeyboard());
    }

    private void saveResource(long userId, DraftResource draft) {
        UUID resourceId = UUID.randomUUID();

        resourceManager.createResource(userId, new Resource(resourceId, draft.name));

        // Лучше хранить структурно (а не draft.login+draft.password)
        String payload = "login=" + draft.login + " password=" + draft.password;
        resourceManager.saveSecret(resourceId, new Secret(UUID.randomUUID(), resourceId, payload));
    }

    private void resetFlow(long userId) {
        states.put(userId, FlowState.NONE);
        drafts.remove(userId);
    }

    // ====== RESOURCE BUTTON HANDLING ======
    private boolean isResourceButton(long userId, String text) {
        if (isSystemButton(text)) {
            return false;
        }

        List<Resource> resources = resourceManager.getResources(userId);
        if (resources == null || resources.isEmpty()) {
            return false;
        }

        for (Resource r : resources) {
            if (r.getName() != null && equalsIgnoreCase(r.getName(), text)) {
                return true;
            }
        }

        return false;
    }

    private static boolean isSystemButton(String text) {
        return equalsIgnoreCase(text, BTN_CLEAR)
                || equalsIgnoreCase(text, BTN_START)
                || equalsIgnoreCase(text, BTN_SIGN_IN)
                || equalsIgnoreCase(text, BTN_SIGN_UP)
                || equalsIgnoreCase(text, BTN_CREATE_RESOURCE)
                || equalsIgnoreCase(text, BTN_GET_ALL)
                || equalsIgnoreCase(text, BTN_NEXT)
                || equalsIgnoreCase(text, BTN_CANCEL)
                || equalsIgnoreCase(text, NO_RESOURCES);
    }

    private void handleResourceClick(long chatId, long userId, String resourceName) {
        List<Resource> resources = resourceManager.getResources(userId);
        if (resources == null || resources.isEmpty()) {
            send(chatId, "Ресурсы не найдены.", mainMenuKeyboard());
            return;
        }

        Resource target = findResourceByName(resources, resourceName);
        if (target == null) {
            send(chatId, "Не нашёл этот ресурс. Открой список заново.", mainMenuKeyboard());
            return;
        }

        Secret secret = resourceManager.getSecret(target.getId());
        String payload = safePayload(secret);

        if (payload == null || payload.isBlank()) {
            send(chatId, "Для ресурса нет секретов.", mainMenuKeyboard());
            return;
        }

        send(chatId, "Ресурс: " + target.getName() + " " + payload, mainMenuKeyboard());
    }

    private static String safePayload(Secret secret) {
        if (secret == null) return null;
        try {
            return secret.getPayload(); // если у тебя другое имя поля/метода — замени здесь
        } catch (Exception ignored) {
            return null;
        }
    }


    private static Resource findResourceByName(List<Resource> resources, String name) {
        for (Resource r : resources) {
            if (r.getName() != null && equalsIgnoreCase(r.getName(), name)) {
                return r;
            }
        }
        return null;
    }

    // ====== KEYBOARDS ======
    private ReplyKeyboardMarkup registerKeyboard() {
        ReplyKeyboardMarkup kb = baseKeyboard();
        kb.setKeyboard(List.of(row(BTN_SIGN_IN, BTN_SIGN_UP, BTN_CLEAR)));
        return kb;
    }

    private ReplyKeyboardMarkup mainMenuKeyboard() {
        ReplyKeyboardMarkup kb = baseKeyboard();
        kb.setKeyboard(List.of(row(BTN_CREATE_RESOURCE, BTN_GET_ALL, BTN_CLEAR)));
        return kb;
    }

    private ReplyKeyboardMarkup nextKeyboard() {
        ReplyKeyboardMarkup kb = baseKeyboard();
        kb.setKeyboard(List.of(row(BTN_NEXT, BTN_CANCEL, BTN_CLEAR)));
        return kb;
    }

    private ReplyKeyboardMarkup cancelOnlyKeyboard() {
        ReplyKeyboardMarkup kb = baseKeyboard();
        kb.setKeyboard(List.of(row(BTN_CANCEL, BTN_CLEAR)));
        return kb;
    }

    private ReplyKeyboardMarkup startOnlyKeyboard() {
        ReplyKeyboardMarkup kb = baseKeyboard();
        kb.setOneTimeKeyboard(false);
        kb.setKeyboard(List.of(row(BTN_START)));
        return kb;
    }

    private ReplyKeyboardMarkup allResourcesKeyboard(Long userId) {
        ReplyKeyboardMarkup kb = baseKeyboard();

        List<Resource> resources = resourceManager.getResources(userId);
        List<KeyboardRow> rows = new ArrayList<>();

        if (resources == null || resources.isEmpty()) {
            rows.add(row(NO_RESOURCES));
        } else {
            // по одному ресурсу в строке — стабильнее, чем все в одну линию
            for (Resource r : resources) {
                rows.add(row(r.getName()));
            }
        }

        rows.add(row(BTN_CLEAR));
        kb.setKeyboard(rows);
        return kb;
    }

    private static ReplyKeyboardMarkup baseKeyboard() {
        ReplyKeyboardMarkup kb = new ReplyKeyboardMarkup();
        kb.setResizeKeyboard(true);
        return kb;
    }

    private static KeyboardRow row(String... buttons) {
        KeyboardRow row = new KeyboardRow();
        for (String b : buttons) {
            row.add(b);
        }
        return row;
    }

    // ====== SEND SAFE ======
    private void send(long chatId, String text, ReplyKeyboardMarkup keyboard) {
        SendMessage msg = SendMessage.builder()
                .chatId(String.valueOf(chatId))
                .text(text)
                .build();
        msg.setReplyMarkup(keyboard);
        safeExecute(msg);
    }

    private static boolean equalsIgnoreCase(String a, String b) {
        return a != null && b != null && a.equalsIgnoreCase(b);
    }

    private void safeExecute(SendMessage msg) {
        try {
            execute(msg);
        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    // ====== TELEGRAM BOT META ======
    @Override
    public String getBotUsername() {
        return "NegroBox_bot";
    }

    @Override
    public String getBotToken() {
        return telegramKey;
    }
}
