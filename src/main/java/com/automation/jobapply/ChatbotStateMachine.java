package com.automation.jobapply;

import org.openqa.selenium.*;
import org.openqa.selenium.support.ui.WebDriverWait;

import java.time.Duration;
import java.util.List;
import java.util.Scanner;
import java.util.concurrent.*;

public class ChatbotStateMachine {

    private boolean hasAnsweredAtLeastOneQuestion = false;

    private final CompletableFuture<Void> completion = new CompletableFuture<>();

    public CompletableFuture<Void> getCompletionFuture() {
        return completion;
    }


    /* ================= FSM ================= */

    private enum State {
        INIT,
        WAITING_FOR_CHATBOT,
        WAITING_FOR_MESSAGE,
        ANSWERING,
        WAITING_FOR_NEXT,
        COMPLETED,
        TIMEOUT
    }

    /* ================= CONFIG ================= */

    private static final long TOTAL_TIMEOUT_MS = 120_000;
    private static final long TICK_MS = 300;

    /* ================= RUNTIME ================= */

    private final WebDriver driver;
    private final WebDriverWait wait;
    private final ScheduledExecutorService executor;

    private State state = State.INIT;
    private long startTime;

    private String lastBotMessage;
    private String currentQuestion;

    public ChatbotStateMachine(WebDriver driver) {
        this.driver = driver;
        this.wait = new WebDriverWait(driver, Duration.ofSeconds(10));
        this.executor = Executors.newSingleThreadScheduledExecutor();
    }

    /* ================= ENTRY ================= */

    public void start() {
        startTime = System.currentTimeMillis();
        executor.scheduleWithFixedDelay(this::tick, 0, TICK_MS, TimeUnit.MILLISECONDS);
    }

    /* ================= TICK ================= */

    private void tick() {
        try {

            // ✅ HARD EXIT: application already completed
            if (isApplyConfirmationPage()) {
                System.out.println("[CHATBOT] Apply confirmation page detected. Closing flow.");
                transition(State.COMPLETED);
                shutdown();
                return;
            }

            if (System.currentTimeMillis() - startTime > TOTAL_TIMEOUT_MS) {
                transition(State.TIMEOUT);
                shutdown();
                return;
            }


            switch (state) {
                case INIT -> transition(State.WAITING_FOR_CHATBOT);
                case WAITING_FOR_CHATBOT -> waitForChatbot();
                case WAITING_FOR_MESSAGE -> detectQuestion();
                case ANSWERING -> answer();
                case WAITING_FOR_NEXT -> waitForNext();
                case COMPLETED, TIMEOUT -> shutdown();
            }

        } catch (Exception ignored) {}
    }

    private boolean isApplyConfirmationPage() {
        try {
            // 1️⃣ Structural container check
            if (!driver.findElements(
                    By.cssSelector("div.applied-job-content")
            ).isEmpty()) {
                return true;
            }

            // 2️⃣ Success icon check
            if (!driver.findElements(
                    By.cssSelector("img[alt='success-icon']")
            ).isEmpty()) {
                return true;
            }

            // 3️⃣ Text-based fallback (safe)
            String bodyText = driver.findElement(By.tagName("body"))
                    .getText()
                    .toLowerCase();

            return bodyText.contains("applied to \"");

        } catch (Exception e) {
            return false;
        }
    }

    /* ================= STATES ================= */

    private void waitForChatbot() {
        if (!driver.findElements(
                By.cssSelector("div.chatbot_Drawer.chatbot_right")
        ).isEmpty()) {
            transition(State.WAITING_FOR_MESSAGE);
        }
    }

    private void detectQuestion() {
        String question = getLatestQuestion(driver);

        if (question == null || question.equals(lastBotMessage)) {
            return;
        }

        currentQuestion = question;
        lastBotMessage = question;
        transition(State.ANSWERING);

    }

    private void answer() {

        String q = currentQuestion.toLowerCase();

        if (ChatBotHandler.handleRadioOrCheckbox(driver, wait)) {
            transition(State.WAITING_FOR_NEXT);
            return;
        }

        if (ChatBotHandler.autoSelectPreferredCities(driver, wait)) {
            transition(State.WAITING_FOR_NEXT);
            return;
        }

        if (ChatBotHandler.isExperienceQuestion(q)) {
            ChatBotHandler.sendText(driver, wait,
                    ChatBotHandler.autoAnswerExperience(q));
            transition(State.WAITING_FOR_NEXT);
            return;
        }

        // Optional manual fallback
        System.out.println("[MANUAL REQUIRED]");
        System.out.println("Question: " + currentQuestion);
        System.out.print("Your answer: ");

        String manualAnswer = new Scanner(System.in).nextLine();
        ChatBotHandler.sendText(driver, wait, manualAnswer);

        hasAnsweredAtLeastOneQuestion = true;
        transition(State.WAITING_FOR_NEXT);
    }

    private void waitForNext() {

        String question = getLatestQuestion(driver);

        if (question != null && !question.equals(lastBotMessage)) {
            currentQuestion = question;
            lastBotMessage = question;
            transition(State.ANSWERING);
            return;
        }

        if (hasAnsweredAtLeastOneQuestion &&
                ChatBotHandler.isChatCompleted(driver)) {
            transition(State.COMPLETED);
        }
    }


    /* ================= HELPERS ================= */

    private void transition(State next) {
        state = next;
    }

    private void shutdown() {
        executor.shutdownNow();
        completion.complete(null);
        System.out.println("[CHATBOT] FSM finished: " + state);
    }


    private String getLatestBotMessage() {
        try {
            List<WebElement> msgs =
                    driver.findElements(By.cssSelector("li.botItem span"));
            if (msgs.isEmpty()) return null;
            return msgs.get(msgs.size() - 1).getText().trim();
        } catch (StaleElementReferenceException e) {
            return null;
        }
    }
    private static boolean isGreeting(String msg) {
        msg = msg.toLowerCase();
        return msg.contains("thank you")
                || msg.contains("showing interest")
                || msg.contains("hi ")
                || msg.contains("hello")
                || msg.contains("welcome");
    }


    private boolean isWelcome(String msg) {
        msg = msg.toLowerCase();
        return msg.contains("welcome")
                || msg.contains("hello")
                || msg.contains("hi")
                || msg.contains("thank you for showing interest");
    }

    private static String getLatestQuestion(WebDriver driver) {
        try {
            List<WebElement> botMessages = driver.findElements(
                    By.cssSelector("li.botItem.chatbot_ListItem span")
            );

            for (int i = botMessages.size() - 1; i >= 0; i--) {
                String text = botMessages.get(i).getText().trim();
                if (text.isBlank()) continue;
                if (isGreeting(text)) continue;
                return text;
            }
            return null;

        } catch (StaleElementReferenceException e) {
            return null;
        }
    }

    private boolean isExternalApplyFlow() {

        String url = driver.getCurrentUrl().toLowerCase();

        // 1️⃣ URL-based detection
        if (url.contains("company-site")
                || url.contains("external")
                || url.contains("redirect")
                || url.contains("applynow")
                || url.contains("ats")) {
            return true;
        }

        // 2️⃣ Page text detection
        String bodyText = driver.findElement(By.tagName("body"))
                .getText()
                .toLowerCase();

        if (bodyText.contains("apply on company site")
                || bodyText.contains("you will be redirected")
                || bodyText.contains("complete your application on")
                || bodyText.contains("external website")
                || bodyText.contains("application submitted")) {
            return true;
        }

        // 3️⃣ Button-based detection
        List<WebElement> externalButtons = driver.findElements(
                By.xpath("//a[contains(text(),'Apply on company site')] | " +
                        "//button[contains(text(),'Apply on company site')]")
        );

        return !externalButtons.isEmpty();
    }


}