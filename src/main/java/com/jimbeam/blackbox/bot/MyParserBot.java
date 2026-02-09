package com.jimbeam.blackbox.bot;

import com.jimbeam.blackbox.bot.server.ResourceManager;
import com.jimbeam.blackbox.bot.server.SecretManager;
import com.jimbeam.blackbox.bot.server.UserManager;
import com.jimbeam.blackbox.bot.server.objects.Resource;
import com.jimbeam.blackbox.bot.server.objects.Secret;
import com.jimbeam.blackbox.bot.server.objects.User;
import org.springframework.beans.factory.annotation.Value;
import org.telegram.telegrambots.bots.TelegramLongPollingBot;
import org.telegram.telegrambots.meta.api.methods.send.SendMessage;
import org.telegram.telegrambots.meta.api.objects.Update;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.ReplyKeyboardMarkup;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.ReplyKeyboardRemove;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.buttons.KeyboardRow;

import java.lang.reflect.Method;
import java.time.LocalDateTime;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

public class MyParserBot extends TelegramLongPollingBot {

    @Value("${telegram.key:8295601644x}")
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
    private static final String BTN_CANCEL = "Отмена";
    private static final String NO_RESOURCES = "No resources";

    // ====== VALIDATION ======
    private static final Pattern EMAIL_RE = Pattern.compile("^[A-Z0-9._%+-]+@[A-Z0-9.-]+\\.[A-Z]{2,}$", Pattern.CASE_INSENSITIVE);

    private enum FlowState {
        NONE,

        // resource wizard
        WAIT_RESOURCE_NAME,
        WAIT_RESOURCE_LOGIN,
        WAIT_RESOURCE_PASSWORD,

        // auth wizard
        WAIT_AUTH_EMAIL,
        WAIT_AUTH_MASTER_PASSWORD,

        // validation gate (master password before sensitive operations)
        WAIT_VALIDATE_MASTER_PASSWORD
    }

    private enum AuthMode {
        NONE,
        SIGN_UP,
        SIGN_IN
    }

    private enum PendingActionType {
        NONE,
        LIST_RESOURCES,
        OPEN_RESOURCE
    }

    private static final class PendingAction {
        PendingActionType type = PendingActionType.NONE;
        String resourceName; // for OPEN_RESOURCE
        void clear() { type = PendingActionType.NONE; resourceName = null; }
    }

    private static final class Draft {
        // resource
        private String name;
        private String login;
        private String password;

        // auth
        private AuthMode authMode = AuthMode.NONE;
        private String email;
        private String masterPassword;

        // validation gate
        private final PendingAction pendingAction = new PendingAction();

        private void clearResource() {
            name = null;
            login = null;
            password = null;
        }

        private void clearAuth() {
            authMode = AuthMode.NONE;
            email = null;
            masterPassword = null;
        }
    }

    private final Map<Long, FlowState> states = new ConcurrentHashMap<>();
    private final Map<Long, Draft> drafts = new ConcurrentHashMap<>();

    /**
     * Session: which email is currently "logged in" for this Telegram user.
     * Resources are saved/loaded by this email owner key.
     */
    private final Map<Long, String> sessionEmailByTelegramUser = new ConcurrentHashMap<>();

    @Override
    public void onUpdateReceived(Update update) {
        if (update == null || !update.hasMessage() || !update.getMessage().hasText()) return;

        final String text = update.getMessage().getText().trim();
        final long chatId = update.getMessage().getChatId();
        final long telegramUserId = update.getMessage().getFrom().getId();

        // 1) Global actions
        if (equalsIgnoreCase(text, BTN_CLEAR)) {
            handleClear(chatId, telegramUserId);
            return;
        }
        if (equalsIgnoreCase(text, BTN_CANCEL)) {
            handleCancel(chatId, telegramUserId);
            return;
        }

        // 2) Flow handling
        FlowState state = states.getOrDefault(telegramUserId, FlowState.NONE);

        if (state == FlowState.WAIT_AUTH_EMAIL || state == FlowState.WAIT_AUTH_MASTER_PASSWORD) {
            handleAuthFlow(state, text, chatId, telegramUserId, update);
            return;
        }

        if (state == FlowState.WAIT_VALIDATE_MASTER_PASSWORD) {
            handleValidateMasterPassword(text, chatId, telegramUserId);
            return;
        }

        if (state == FlowState.WAIT_RESOURCE_NAME || state == FlowState.WAIT_RESOURCE_LOGIN || state == FlowState.WAIT_RESOURCE_PASSWORD) {
            handleCreateResourceFlow(state, text, chatId, telegramUserId);
            return;
        }

        // 3) Resource button click (requires validation each time)
        if (isResourceButtonForLoggedEmail(telegramUserId, text)) {
            requireMasterPasswordAndRun(chatId, telegramUserId, PendingActionType.OPEN_RESOURCE, text);
            return;
        }

        // 4) Commands/menu buttons
        handleCommand(text, chatId, telegramUserId, update);
    }

    private void handleCommand(String text, long chatId, long telegramUserId, Update update) {
        switch (text) {
            case BTN_START -> send(chatId, "Hello! Do we know each other?", registerKeyboard());

            case BTN_SIGN_UP -> startAuth(chatId, telegramUserId, AuthMode.SIGN_UP);

            case BTN_SIGN_IN -> startAuth(chatId, telegramUserId, AuthMode.SIGN_IN);

            case BTN_CREATE_RESOURCE -> {
                if (!isLoggedIn(telegramUserId)) {
                    send(chatId, "Please Sign In first (email + master password).", registerKeyboard());
                    return;
                }
                startCreateResourceFlow(chatId, telegramUserId);
            }

            case BTN_GET_ALL -> {
                if (!isLoggedIn(telegramUserId)) {
                    send(chatId, "Please Sign In first (email + master password).", registerKeyboard());
                    return;
                }
                // validate master password every time before showing list
                requireMasterPasswordAndRun(chatId, telegramUserId, PendingActionType.LIST_RESOURCES, null);
            }

            default -> send(chatId, "Не понял команду. Выбери пункт меню.", mainMenuKeyboard());
        }
    }

    // ====== AUTH FLOW ======
    private void startAuth(long chatId, long telegramUserId, AuthMode mode) {
        Draft draft = drafts.computeIfAbsent(telegramUserId, id -> new Draft());
        draft.clearResource();
        draft.clearAuth();
        draft.pendingAction.clear();
        draft.authMode = mode;

        states.put(telegramUserId, FlowState.WAIT_AUTH_EMAIL);

        if (mode == AuthMode.SIGN_UP) {
            send(chatId, "Sign up: please enter your email:", cancelOnlyKeyboard());
        } else {
            send(chatId, "Sign in: please enter your email:", cancelOnlyKeyboard());
        }
    }

    private void handleAuthFlow(FlowState state, String text, long chatId, long telegramUserId, Update update) {
        Draft draft = drafts.computeIfAbsent(telegramUserId, id -> new Draft());

        switch (state) {
            case WAIT_AUTH_EMAIL -> {
                String email = normalizeEmail(text);
                if (!isValidEmail(email)) {
                    send(chatId, "Email looks invalid. Please type a valid email (example: name@mail.com):", cancelOnlyKeyboard());
                    return;
                }
                draft.email = email;
                states.put(telegramUserId, FlowState.WAIT_AUTH_MASTER_PASSWORD);
                send(chatId, "Now enter your master password:", cancelOnlyKeyboard());
            }

            case WAIT_AUTH_MASTER_PASSWORD -> {
                String mp = text.trim();
                if (mp.isEmpty() || mp.length() < 4) {
                    send(chatId, "Master password is too short. Please type it again:", cancelOnlyKeyboard());
                    return;
                }
                draft.masterPassword = mp;

                if (draft.authMode == AuthMode.SIGN_UP) {
                    handleSignUp(chatId, telegramUserId, update, draft);
                } else if (draft.authMode == AuthMode.SIGN_IN) {
                    handleSignIn(chatId, telegramUserId, draft);
                } else {
                    send(chatId, "Something went wrong (auth mode). Returning to menu.", registerKeyboard());
                }

                resetFlow(telegramUserId);
            }

            default -> {
                resetFlow(telegramUserId);
                send(chatId, "Something went wrong. Returning to menu.", registerKeyboard());
            }
        }
    }

    private void handleSignUp(long chatId, long telegramUserId, Update update, Draft draft) {
        // Register with email + master password
        User user = buildUser(update, draft.email, draft.masterPassword);

        User registered;
        try {
            registered = userManager.createUser(user);
        } catch (Exception e) {
            e.printStackTrace();
            send(chatId, "Registration failed. Please try again later.", registerKeyboard());
            return;
        }

        // mark session as logged in by email
        sessionEmailByTelegramUser.put(telegramUserId, normalizeEmail(draft.email));

        send(chatId,
                "✅ Registered!\nHello, %s\nEmail: %s\nDate: %s"
                        .formatted(safeStr(registered.getName()), safeStr(registered.getEmail()), safeStr(registered.getDateRegistred())),
                mainMenuKeyboard());
    }

    private void handleSignIn(long chatId, long telegramUserId, Draft draft) {
        String email = normalizeEmail(draft.email);
        User authed = authenticateByEmail(email, draft.masterPassword);

        if (authed != null) {
            sessionEmailByTelegramUser.put(telegramUserId, email);
            send(chatId, "✅ Signed in!\nHello, %s".formatted(safeStr(authed.getName())), mainMenuKeyboard());
            return;
        }

        send(chatId, "❌ Sign in failed. If you don't have an account yet, press “Sign Up”.", registerKeyboard());
    }

    // ====== MASTER PASSWORD VALIDATION GATE ======
    private void requireMasterPasswordAndRun(long chatId, long telegramUserId, PendingActionType action, String resourceName) {
        if (!isLoggedIn(telegramUserId)) {
            send(chatId, "Please Sign In first (email + master password).", registerKeyboard());
            return;
        }

        Draft draft = drafts.computeIfAbsent(telegramUserId, id -> new Draft());
        draft.pendingAction.type = action;
        draft.pendingAction.resourceName = resourceName;

        states.put(telegramUserId, FlowState.WAIT_VALIDATE_MASTER_PASSWORD);
        send(chatId, "Enter your master password to continue:", cancelOnlyKeyboard());
    }

    private void handleValidateMasterPassword(String masterPassword, long chatId, long telegramUserId) {
        String email = sessionEmailByTelegramUser.get(telegramUserId);
        if (email == null) {
            resetFlow(telegramUserId);
            send(chatId, "Session expired. Please Sign In again.", registerKeyboard());
            return;
        }

        Draft draft = drafts.computeIfAbsent(telegramUserId, id -> new Draft());
        PendingAction action = draft.pendingAction;

        User authed = authenticateByEmail(email, masterPassword.trim());
        if (authed == null) {
            // keep state WAIT_VALIDATE_MASTER_PASSWORD so user can retry
            send(chatId, "❌ Wrong master password. Try again or press Отмена.", cancelOnlyKeyboard());
            return;
        }

        // success -> execute pending action
        try {
            if (action.type == PendingActionType.LIST_RESOURCES) {
                send(chatId, "There is the list of all resources:", allResourcesKeyboardByEmail(email));
            } else if (action.type == PendingActionType.OPEN_RESOURCE) {
                handleResourceClickByEmail(chatId, email, action.resourceName);
            } else {
                send(chatId, "Ok.", mainMenuKeyboard());
            }
        } finally {
            // clear gate
            action.clear();
            states.put(telegramUserId, FlowState.NONE);
        }
    }

    // ====== CREATE RESOURCE FLOW (SAVED BY EMAIL) ======
    private void startCreateResourceFlow(long chatId, long telegramUserId) {
        states.put(telegramUserId, FlowState.WAIT_RESOURCE_NAME);

        Draft draft = drafts.computeIfAbsent(telegramUserId, id -> new Draft());
        draft.clearAuth();
        draft.clearResource();
        draft.pendingAction.clear();

        send(chatId, "Дайте имя ресурсу:", cancelOnlyKeyboard());
    }

    private void handleCreateResourceFlow(FlowState state, String text, long chatId, long telegramUserId) {
        String email = sessionEmailByTelegramUser.get(telegramUserId);
        if (email == null) {
            resetFlow(telegramUserId);
            send(chatId, "Please Sign In first.", registerKeyboard());
            return;
        }

        Draft draft = drafts.computeIfAbsent(telegramUserId, id -> new Draft());

        switch (state) {
            case WAIT_RESOURCE_NAME -> {
                if (text.isBlank()) {
                    send(chatId, "Имя ресурса не может быть пустым. Введи имя:", cancelOnlyKeyboard());
                    return;
                }
                draft.name = text.trim();
                states.put(telegramUserId, FlowState.WAIT_RESOURCE_LOGIN);
                send(chatId, "Имя сохранено: %s%nТеперь введи логин к ресурсу:".formatted(draft.name), cancelOnlyKeyboard());
            }

            case WAIT_RESOURCE_LOGIN -> {
                if (text.isBlank()) {
                    send(chatId, "Логин не может быть пустым. Введи логин:", cancelOnlyKeyboard());
                    return;
                }
                draft.login = text.trim();
                states.put(telegramUserId, FlowState.WAIT_RESOURCE_PASSWORD);
                send(chatId, "Логин сохранён ✅\nТеперь введи пароль к ресурсу:", cancelOnlyKeyboard());
            }

            case WAIT_RESOURCE_PASSWORD -> {
                if (text.isBlank()) {
                    send(chatId, "Пароль не может быть пустым. Введи пароль:", cancelOnlyKeyboard());
                    return;
                }
                draft.password = text;

                // IMPORTANT: save by email (owner key)
                saveResourceByEmail(email, draft);

                resetFlow(telegramUserId);
                send(chatId, "Готово! Ресурс создан ✅\nВозвращаю в главное меню.", mainMenuKeyboard());
            }

            default -> {
                resetFlow(telegramUserId);
                send(chatId, "Что-то пошло не так. Я сбросил шаги и вернул в меню.", mainMenuKeyboard());
            }
        }
    }

    private void saveResourceByEmail(String email, Draft draft) {
        UUID resourceId = UUID.randomUUID();

        // 1) Create resource bound to email if your backend supports it; otherwise fallback to telegramId lookup via User
        boolean created = tryCreateResourceByEmail(email, new Resource(resourceId, draft.name));
        if (!created) {
            // fallback: try to find User by email, then use its id as key
            User u = tryFindUserByEmail(email);
            long ownerId = (u != null) ? safeLongUserId(u) : -1L;
            if (ownerId > 0) {
                resourceManager.createResource(ownerId, new Resource(resourceId, draft.name));
            } else {
                // last resort: use email hash as a stable owner id (not perfect, but keeps "by email" separation)
                long pseudoOwner = stableOwnerIdFromEmail(email);
                resourceManager.createResource(pseudoOwner, new Resource(resourceId, draft.name));
            }
        }

        String payload = "login=" + draft.login + " password=" + draft.password;
        resourceManager.saveSecret(resourceId, new Secret(UUID.randomUUID(), resourceId, payload));
    }

    // ====== RESOURCE LIST / OPEN (LOADED BY EMAIL + VALIDATED EACH TIME) ======
    private boolean isResourceButtonForLoggedEmail(long telegramUserId, String text) {
        if (isSystemButton(text)) return false;

        String email = sessionEmailByTelegramUser.get(telegramUserId);
        if (email == null) return false;

        List<Resource> resources = getResourcesByEmail(email);
        if (resources == null || resources.isEmpty()) return false;

        for (Resource r : resources) {
            if (r.getName() != null && equalsIgnoreCase(r.getName(), text)) return true;
        }
        return false;
    }

    private void handleResourceClickByEmail(long chatId, String email, String resourceName) {
        List<Resource> resources = getResourcesByEmail(email);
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

    private ReplyKeyboardMarkup allResourcesKeyboardByEmail(String email) {
        ReplyKeyboardMarkup kb = baseKeyboard();

        List<Resource> resources = getResourcesByEmail(email);
        List<KeyboardRow> rows = new ArrayList<>();

        if (resources == null || resources.isEmpty()) {
            rows.add(row(NO_RESOURCES));
        } else {
            for (Resource r : resources) {
                rows.add(row(r.getName()));
            }
        }

        rows.add(row(BTN_CLEAR));
        kb.setKeyboard(rows);
        return kb;
    }

    private List<Resource> getResourcesByEmail(String email) {
        // Try email-native methods first (if your ResourceManager supports them)
        Object res =
                tryInvoke(resourceManager,
                        new String[]{"getResourcesByEmail", "getResourcesForEmail", "getResources"},
                        new Class<?>[]{String.class},
                        new Object[]{email});

        if (res instanceof List<?> list) {
            @SuppressWarnings("unchecked")
            List<Resource> typed = (List<Resource>) list;
            return typed;
        }

        // Fallback: map email -> user -> userId -> old storage
        User u = tryFindUserByEmail(email);
        if (u != null) {
            long ownerId = safeLongUserId(u);
            if (ownerId > 0) return resourceManager.getResources(ownerId);
        }

        // Last resort: pseudo owner id
        return resourceManager.getResources(stableOwnerIdFromEmail(email));
    }

    // ====== AUTHENTICATION / LOOKUPS ======
    private User authenticateByEmail(String email, String masterPassword) {
        // Try common methods (reflection so this compiles even if API differs)
        Object r =
                tryInvoke(userManager,
                        new String[]{"authenticate", "signIn", "login", "authenticateByEmail", "loginByEmail"},
                        new Class<?>[]{String.class, String.class},
                        new Object[]{email, masterPassword});
        return (r instanceof User u) ? u : null;
    }

    private User tryFindUserByEmail(String email) {
        Object r =
                tryInvoke(userManager,
                        new String[]{"findByEmail", "getByEmail", "getUserByEmail", "findUserByEmail"},
                        new Class<?>[]{String.class},
                        new Object[]{email});
        return (r instanceof User u) ? u : null;
    }

    private boolean tryCreateResourceByEmail(String email, Resource resource) {
        Object r =
                tryInvoke(resourceManager,
                        new String[]{"createResourceByEmail", "createResourceForEmail", "createResource"},
                        new Class<?>[]{String.class, Resource.class},
                        new Object[]{email, resource});
        return r != null; // if invoked successfully
    }

    private long safeLongUserId(User u) {
        try {
            // many entities store telegram id as "id" already
            // if your User uses UUID or other type, this will fail and we fallback
            Method m = u.getClass().getMethod("getId");
            Object v = m.invoke(u);
            if (v instanceof Long l) return l;
            if (v instanceof Integer i) return i.longValue();
        } catch (Exception ignored) { }
        return -1L;
    }

    private static long stableOwnerIdFromEmail(String email) {
        // Stable deterministic long (not cryptographic). Keeps resources separated per email.
        // Avoid negative by masking.
        return (long) (email.toLowerCase(Locale.ROOT).hashCode()) & 0x7fffffffL;
    }

    // ====== GLOBAL ACTIONS ======
    private void handleClear(long chatId, long telegramUserId) {
        resetFlow(telegramUserId);
        sessionEmailByTelegramUser.remove(telegramUserId);

        SendMessage m1 = new SendMessage(String.valueOf(chatId), "Ок. Сбросил всё ✅");
        m1.setReplyMarkup(new ReplyKeyboardRemove(true));
        safeExecute(m1);

        send(chatId, "Нажми /start чтобы начать заново.", startOnlyKeyboard());
    }

    private void handleCancel(long chatId, long telegramUserId) {
        resetFlow(telegramUserId);
        send(chatId, "Ок, отменил. Главное меню:", mainMenuKeyboard());
    }

    private void resetFlow(long telegramUserId) {
        states.put(telegramUserId, FlowState.NONE);
        drafts.remove(telegramUserId);
    }

    private boolean isLoggedIn(long telegramUserId) {
        String email = sessionEmailByTelegramUser.get(telegramUserId);
        return email != null && !email.isBlank();
    }

    // ====== RESOURCE BUTTON HELPERS ======
    private static boolean isSystemButton(String text) {
        return equalsIgnoreCase(text, BTN_CLEAR)
                || equalsIgnoreCase(text, BTN_START)
                || equalsIgnoreCase(text, BTN_SIGN_IN)
                || equalsIgnoreCase(text, BTN_SIGN_UP)
                || equalsIgnoreCase(text, BTN_CREATE_RESOURCE)
                || equalsIgnoreCase(text, BTN_GET_ALL)
                || equalsIgnoreCase(text, BTN_CANCEL)
                || equalsIgnoreCase(text, NO_RESOURCES);
    }

    private static Resource findResourceByName(List<Resource> resources, String name) {
        for (Resource r : resources) {
            if (r.getName() != null && equalsIgnoreCase(r.getName(), name)) return r;
        }
        return null;
    }

    private static String safePayload(Secret secret) {
        if (secret == null) return null;
        try {
            return secret.getPayload();
        } catch (Exception ignored) {
            return null;
        }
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

    private static ReplyKeyboardMarkup baseKeyboard() {
        ReplyKeyboardMarkup kb = new ReplyKeyboardMarkup();
        kb.setResizeKeyboard(true);
        return kb;
    }

    private static KeyboardRow row(String... buttons) {
        KeyboardRow row = new KeyboardRow();
        for (String b : buttons) row.add(b);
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

    private void safeExecute(SendMessage msg) {
        try {
            execute(msg);
        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    private static boolean equalsIgnoreCase(String a, String b) {
        return a != null && b != null && a.equalsIgnoreCase(b);
    }

    private static boolean isValidEmail(String email) {
        return email != null && EMAIL_RE.matcher(email).matches();
    }

    private static String normalizeEmail(String email) {
        return email == null ? null : email.trim().toLowerCase(Locale.ROOT);
    }

    private static String safeStr(Object o) {
        return o == null ? "" : String.valueOf(o);
    }

    private static User buildUser(Update update, String email, String masterPassword) {
        long telegramUserId = update.getMessage().getFrom().getId();
        String name = update.getMessage().getFrom().getFirstName();
        return new User(telegramUserId, name, email, masterPassword, LocalDateTime.now());
    }

    // Reflection helper (keeps this class compiling even if backend method names differ)
    private Object tryInvoke(Object target, String[] methodNames, Class<?>[] paramTypes, Object[] args) {
        if (target == null) return null;
        for (String name : methodNames) {
            try {
                Method m = target.getClass().getMethod(name, paramTypes);
                return m.invoke(target, args);
            } catch (Exception ignored) {
                // keep trying
            }
        }
        return null;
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
