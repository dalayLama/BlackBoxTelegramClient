package com.example.bot;

import com.example.bot.server.ResourceManager;
import com.example.bot.server.SecretManager;
import com.example.bot.server.UserManager;
import com.example.bot.server.objects.Resource;
import com.example.bot.server.objects.Secret;
import com.example.bot.server.objects.User;
import org.telegram.telegrambots.bots.TelegramLongPollingBot;
import org.telegram.telegrambots.meta.api.methods.send.SendMessage;
import org.telegram.telegrambots.meta.api.objects.Update;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.ReplyKeyboardMarkup;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.ReplyKeyboardRemove;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.buttons.KeyboardRow;

import java.time.LocalDateTime;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;





public class MyParserBot extends TelegramLongPollingBot {

    private final SecretManager secretManager;
    private final UserManager userManager;
    private final ResourceManager resourceManager;

    public MyParserBot(SecretManager secretManager, UserManager userManager, ResourceManager resourceManager) {
        this.secretManager = secretManager;
        this.userManager = userManager;
        this.resourceManager = resourceManager;
    }

    // ====== FLOW STATE ======
    private enum FlowState {
        NONE,
        WAIT_RESOURCE_NAME,
        WAIT_RESOURCE_LOGIN,
        WAIT_RESOURCE_PASSWORD
    }

    private static class DraftResource {
        String name;
        String login;
        String password;
    }

    private final Map<Long, FlowState> states = new ConcurrentHashMap<>();
    private final Map<Long, DraftResource> drafts = new ConcurrentHashMap<>();

    // ====== BUTTON TEXTS ======
    private static final String BTN_SIGN_IN = "Sign In";
    private static final String BTN_SIGN_UP = "Sign Up";

    private static final String BTN_CREATE_RESOURCE = "Create Resource";
    private static final String BTN_GET_ALL = "Get All Resources";

    private static final String BTN_NEXT = "Далее";
    private static final String BTN_CANCEL = "Отмена";

    private static final String BTN_CLEAR = "clear";

    @Override
    public void onUpdateReceived(Update update) {
        if (!update.hasMessage() || !update.getMessage().hasText()) return;

        String text = update.getMessage().getText().trim();
        long chatId = update.getMessage().getChatId();
        long userId = update.getMessage().getFrom().getId();

        User user = new User(
                userId,
                update.getMessage().getFrom().getFirstName(),
                LocalDateTime.now()
        );

        // ====== CLEAR (global) ======
        if (text.equalsIgnoreCase(BTN_CLEAR)) {
            resetFlow(userId);

            // убираем клавиатуру
            SendMessage m1 = new SendMessage(String.valueOf(chatId), "Ок. Сбросил всё ✅");
            m1.setReplyMarkup(new ReplyKeyboardRemove(true));
            safeExecute(m1);

            // показываем только /start
            SendMessage m2 = new SendMessage(String.valueOf(chatId), "Нажми /start чтобы начать заново.");
            m2.setReplyMarkup(startOnlyKeyboard());
            safeExecute(m2);
            return;
        }

        // ====== CANCEL (global in flow) ======
        if (text.equalsIgnoreCase(BTN_CANCEL)) {
            resetFlow(userId);
            SendMessage m = new SendMessage(String.valueOf(chatId), "Ок, отменил. Главное меню:");
            m.setReplyMarkup(mainMenuKeyboard());
            safeExecute(m);
            return;
        }

        // ====== FLOW HANDLING ======
        FlowState state = states.getOrDefault(userId, FlowState.NONE);
        if (state != FlowState.NONE) {
            handleCreateResourceFlow(state, text, chatId, userId);
            return;
        }

        // ====== RESOURCE CLICK HANDLING (when user taps resource button) ======
        // Важно: это должно быть ДО дефолтного "Не понял", иначе не отработает.
        if (isResourceButton(userId, text)) {
            handleResourceClick(chatId, userId, text);
            return;
        }

        // ====== NORMAL COMMANDS ======
        SendMessage msg;

        if (Objects.equals(text, "/start")) {
            msg = SendMessage.builder()
                    .chatId(String.valueOf(chatId))
                    .text("Hello! Do we know each other?")
                    .build();
            msg.setReplyMarkup(registerKeyboard());
            safeExecute(msg);
            return;
        }

        if (Objects.equals(text, BTN_SIGN_UP)) {
            User registeredUser = userManager.createUser(user);

            msg = SendMessage.builder()
                    .chatId(String.valueOf(chatId))
                    .text("Hello, %s! You registered at %s"
                            .formatted(registeredUser.getName(), registeredUser.getDateRegistred()))
                    .build();
            msg.setReplyMarkup(mainMenuKeyboard());
            safeExecute(msg);
            return;
        }

        if (Objects.equals(text, BTN_SIGN_IN)) {
            User registeredUser = userManager.getUser(user);

            msg = SendMessage.builder()
                    .chatId(String.valueOf(chatId))
                    .text("Hello, %s! You registered at %s"
                            .formatted(registeredUser.getName(), registeredUser.getDateRegistred()))
                    .build();
            msg.setReplyMarkup(mainMenuKeyboard());
            safeExecute(msg);
            return;
        }

        if (Objects.equals(text, BTN_CREATE_RESOURCE)) {
            startCreateResourceFlow(chatId, userId);
            return;
        }

        if (Objects.equals(text, BTN_GET_ALL)) {
            msg = new SendMessage(String.valueOf(chatId), "There is the list of all resources:");
            msg.setReplyMarkup(allResourcesKeyboard(userId));
            safeExecute(msg);
            return;
        }

        // default
        msg = new SendMessage(String.valueOf(chatId), "Не понял команду. Выбери пункт меню.");
        msg.setReplyMarkup(mainMenuKeyboard());
        safeExecute(msg);
    }

    // ====== FLOW START ======
    private void startCreateResourceFlow(long chatId, long userId) {
        states.put(userId, FlowState.WAIT_RESOURCE_NAME);
        drafts.put(userId, new DraftResource());

        SendMessage msg = new SendMessage(String.valueOf(chatId), "Дайте имя ресурсу:");
        msg.setReplyMarkup(cancelOnlyKeyboard());
        safeExecute(msg);
    }

    // ====== FLOW HANDLER ======
    private void handleCreateResourceFlow(FlowState state, String text, long chatId, long userId) {
        DraftResource draft = drafts.computeIfAbsent(userId, id -> new DraftResource());

        switch (state) {
            case WAIT_RESOURCE_NAME -> {
                if (text.equalsIgnoreCase(BTN_NEXT)) {
                    SendMessage m = new SendMessage(String.valueOf(chatId), "Сначала введи имя ресурса текстом 🙂");
                    m.setReplyMarkup(cancelOnlyKeyboard());
                    safeExecute(m);
                    return;
                }

                draft.name = text;

                states.put(userId, FlowState.WAIT_RESOURCE_LOGIN);

                SendMessage m = new SendMessage(String.valueOf(chatId),
                        "Имя сохранено: " + draft.name + "\nТеперь введи логин к ресурсу:");
                m.setReplyMarkup(nextKeyboard());
                safeExecute(m);
            }

            case WAIT_RESOURCE_LOGIN -> {
                if (!text.equalsIgnoreCase(BTN_NEXT)) {
                    draft.login = text;

                    SendMessage m = new SendMessage(String.valueOf(chatId),
                            "Логин сохранён ✅\nНажми «Далее», чтобы перейти к паролю.");
                    m.setReplyMarkup(nextKeyboard());
                    safeExecute(m);
                    return;
                }

                // нажали "Далее" -> просим пароль
                states.put(userId, FlowState.WAIT_RESOURCE_PASSWORD);

                SendMessage m = new SendMessage(String.valueOf(chatId),
                        "Введи пароль к ресурсу:");
                m.setReplyMarkup(nextKeyboard());
                safeExecute(m);
            }

            case WAIT_RESOURCE_PASSWORD -> {
                if (text.equalsIgnoreCase(BTN_NEXT)) {
                    SendMessage m = new SendMessage(String.valueOf(chatId), "Сначала введи пароль текстом 🙂");
                    m.setReplyMarkup(nextKeyboard());
                    safeExecute(m);
                    return;
                }

                draft.password = text;

                // ====== SAVE RESOURCE + SECRET ======
                UUID resourceId = UUID.randomUUID();
                resourceManager.createResource(userId, new Resource(resourceId, draft.name));

                // Лучше хранить структурно (а не draft.login+draft.password)
                String payload = "login=" + draft.login + "\npassword=" + draft.password;
                resourceManager.saveSecret(resourceId, new Secret(UUID.randomUUID(), resourceId, payload));

                resetFlow(userId);

                SendMessage m = new SendMessage(String.valueOf(chatId),
                        "Готово! Ресурс создан ✅\nВозвращаю в главное меню.");
                m.setReplyMarkup(mainMenuKeyboard());
                safeExecute(m);
            }
        }
    }

    private void resetFlow(long userId) {
        states.put(userId, FlowState.NONE);
        drafts.remove(userId);
    }

    // ====== RESOURCE BUTTON DETECTION ======
    private boolean isResourceButton(long userId, String text) {
        // исключаем системные кнопки/команды
        if (text.equalsIgnoreCase(BTN_CLEAR)) return false;
        if (text.equalsIgnoreCase("/start")) return false;
        if (text.equalsIgnoreCase(BTN_SIGN_IN)) return false;
        if (text.equalsIgnoreCase(BTN_SIGN_UP)) return false;
        if (text.equalsIgnoreCase(BTN_CREATE_RESOURCE)) return false;
        if (text.equalsIgnoreCase(BTN_GET_ALL)) return false;
        if (text.equalsIgnoreCase(BTN_NEXT)) return false;
        if (text.equalsIgnoreCase(BTN_CANCEL)) return false;
        if (text.equalsIgnoreCase("No resources")) return false;

        List<Resource> resources = resourceManager.getResources(userId);
        if (resources == null) return false;

        for (Resource r : resources) {
            if (r.getName() != null && r.getName().equalsIgnoreCase(text)) {
                return true;
            }
        }
        return false;
    }

    private void handleResourceClick(long chatId, long userId, String resourceName) {
        List<Resource> resources = resourceManager.getResources(userId);
        if (resources == null) {
            SendMessage m = new SendMessage(String.valueOf(chatId), "Ресурсы не найдены.");
            m.setReplyMarkup(mainMenuKeyboard());
            safeExecute(m);
            return;
        }

        Resource target = null;
        for (Resource r : resources) {
            if (r.getName() != null && r.getName().equalsIgnoreCase(resourceName)) {
                target = r;
                break;
            }
        }

        if (target == null) {
            SendMessage m = new SendMessage(String.valueOf(chatId), "Не нашёл этот ресурс. Открой список заново.");
            m.setReplyMarkup(mainMenuKeyboard());
            safeExecute(m);
            return;
        }

        Secret secret = resourceManager.getSecret(target.getId());

        if (secret == null) {
            SendMessage m = new SendMessage(String.valueOf(chatId), "Для ресурса нет секретов.");
            m.setReplyMarkup(mainMenuKeyboard());
            safeExecute(m);
            return;
        }

        String value = null;
        try {
            value = secret.getPayload(); // если у тебя другое имя поля/метода — замени здесь
        } catch (Exception ignored) { }

        if (value == null || value.isBlank()) {
            SendMessage m = new SendMessage(String.valueOf(chatId), "Секрет пустой/не найден.");
            m.setReplyMarkup(mainMenuKeyboard());
            safeExecute(m);
            return;
        }

        SendMessage m = new SendMessage(
                String.valueOf(chatId),
                "Ресурс: " + target.getName() + "\n\n" + value
        );
        m.setReplyMarkup(mainMenuKeyboard());
        safeExecute(m);
    }

    // ====== KEYBOARDS ======

    private ReplyKeyboardMarkup registerKeyboard() {
        ReplyKeyboardMarkup kb = new ReplyKeyboardMarkup();
        kb.setResizeKeyboard(true);

        List<KeyboardRow> rows = new ArrayList<>();
        KeyboardRow row = new KeyboardRow();
        row.add(BTN_SIGN_IN);
        row.add(BTN_SIGN_UP);
        row.add(BTN_CLEAR);
        rows.add(row);

        kb.setKeyboard(rows);
        return kb;
    }

    private ReplyKeyboardMarkup mainMenuKeyboard() {
        ReplyKeyboardMarkup kb = new ReplyKeyboardMarkup();
        kb.setResizeKeyboard(true);

        List<KeyboardRow> rows = new ArrayList<>();
        KeyboardRow row = new KeyboardRow();
        row.add(BTN_CREATE_RESOURCE);
        row.add(BTN_GET_ALL);
        row.add(BTN_CLEAR);
        rows.add(row);

        kb.setKeyboard(rows);
        return kb;
    }

    private ReplyKeyboardMarkup nextKeyboard() {
        ReplyKeyboardMarkup kb = new ReplyKeyboardMarkup();
        kb.setResizeKeyboard(true);

        List<KeyboardRow> rows = new ArrayList<>();
        KeyboardRow row = new KeyboardRow();
        row.add(BTN_NEXT);
        row.add(BTN_CANCEL);
        row.add(BTN_CLEAR);
        rows.add(row);

        kb.setKeyboard(rows);
        return kb;
    }

    private ReplyKeyboardMarkup cancelOnlyKeyboard() {
        ReplyKeyboardMarkup kb = new ReplyKeyboardMarkup();
        kb.setResizeKeyboard(true);

        List<KeyboardRow> rows = new ArrayList<>();
        KeyboardRow row = new KeyboardRow();
        row.add(BTN_CANCEL);
        row.add(BTN_CLEAR);
        rows.add(row);

        kb.setKeyboard(rows);
        return kb;
    }

    private ReplyKeyboardMarkup startOnlyKeyboard() {
        ReplyKeyboardMarkup kb = new ReplyKeyboardMarkup();
        kb.setResizeKeyboard(true);
        kb.setOneTimeKeyboard(false);

        List<KeyboardRow> rows = new ArrayList<>();
        KeyboardRow row = new KeyboardRow();
        row.add("/start");
        rows.add(row);

        kb.setKeyboard(rows);
        return kb;
    }

    private ReplyKeyboardMarkup allResourcesKeyboard(Long userId) {
        ReplyKeyboardMarkup kb = new ReplyKeyboardMarkup();
        kb.setResizeKeyboard(true);

        List<Resource> resources = resourceManager.getResources(userId);

        List<KeyboardRow> rows = new ArrayList<>();

        if (resources == null || resources.isEmpty()) {
            KeyboardRow r = new KeyboardRow();
            r.add("No resources");
            rows.add(r);
        } else {
            // по одному ресурсу в строке — стабильнее, чем все в одну линию
            for (Resource resource : resources) {
                KeyboardRow r = new KeyboardRow();
                r.add(resource.getName());
                rows.add(r);
            }
        }

        KeyboardRow controls = new KeyboardRow();
        controls.add(BTN_CLEAR);
        rows.add(controls);

        kb.setKeyboard(rows);
        return kb;
    }

    // ====== EXECUTE SAFE ======
    private void safeExecute(SendMessage msg) {
        try {
            execute(msg);
        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    @Override
    public String getBotUsername() {
        return "NegroBox_bot";
    }

    @Override
    public String getBotToken() {
        String telegramKey = System.getenv("TELEGRAM_KEY");
        if (telegramKey == null) {
            throw new RuntimeException("Telegram Key Token is not found in env");
        }
        return telegramKey;
    }
}
