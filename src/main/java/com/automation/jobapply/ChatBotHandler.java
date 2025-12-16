package com.automation.jobapply;

import org.checkerframework.checker.units.qual.A;
import org.openqa.selenium.*;
import org.openqa.selenium.support.ui.ExpectedConditions;
import org.openqa.selenium.support.ui.WebDriverWait;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Duration;
import java.util.*;
import java.util.stream.Collectors;

public class ChatBotHandler {

    // ================== RETRY & TIMEOUT CONFIG ==================
    private static boolean awaitingNewQuestion = false;

    private static final int MAX_RETRIES_PER_QUESTION = 3;
    private static final long PER_QUESTION_TIMEOUT_MS = 20_000; // 20 sec
    private static final long TOTAL_CHAT_TIMEOUT_MS   = 120_000; // 2 min

    // Track retries
    private static final Map<String, Integer> retryCount = new HashMap<>();

    // Chat start time
    private static long chatStartTime;

// ================== LOGGING ==================

    private static final String CHAT_LOG_FILE =
            "chatbot-log-" + System.currentTimeMillis() + ".txt";

    private static final Scanner SCANNER = new Scanner(System.in);

    /* ================= CONFIG ================= */

    private static final Duration CHAT_WAIT = Duration.ofSeconds(20);

    private static final Set<String> PREFERRED_CITIES = Set.of(
            "Chennai", "Bengaluru"
    );

    private static final String RESUME_PATH =
            "C:\\Users\\YOUR_NAME\\Documents\\Resume.pdf";

    private static final Map<String, String> EXPERIENCE_MAP = Map.of(
            "java", "5",
            "backend", "5",
            "kafka", "2",
            "microservice", "4",
            "spring", "4",
            "default", "3"
    );

    private static final List<String> COMPLETION_KEYWORDS = List.of(
            "thank you",
            "successfully applied",
            "application submitted"
    );

    private static final List<String> IGNORE_KEYWORDS = List.of(
            "thank you for showing interest",
            "kindly answer",
            "hi ",
            "hello "
    );
    private static synchronized void logLine(String line) {
        try {
            Files.writeString(
                    Path.of(CHAT_LOG_FILE),
                    line + System.lineSeparator(),
                    StandardOpenOption.CREATE,
                    StandardOpenOption.APPEND
            );
        } catch (Exception ignored) {}
    }

    private static boolean hasExceededRetries(String question) {
        int count = retryCount.getOrDefault(question, 0) + 1;
        retryCount.put(question, count);
        return count > MAX_RETRIES_PER_QUESTION;
    }

    private static boolean isTotalChatTimedOut() {
        return System.currentTimeMillis() - chatStartTime > TOTAL_CHAT_TIMEOUT_MS;
    }


    /* ================= ENTRY POINT ================= */

    public static void handleChatbotIfPresent(WebDriver driver) {


        WebDriverWait wait = new WebDriverWait(driver, CHAT_WAIT);

        try {
            wait.until(ExpectedConditions.visibilityOfElementLocated(
                    By.cssSelector("div.chatbot_Drawer.chatbot_right")
            ));
        } catch (TimeoutException e) {
            System.out.println("No chatbot appeared.");
            return;
        }

        chatStartTime = System.currentTimeMillis();
        logLine("===== CHATBOT STARTED =====");

        String lastQuestion = null;

        while (true) {

            if (isTotalChatTimedOut()) {
                logLine("[SYSTEM] Total timeout");
                break;
            }

            if (!isChatStillOpen(driver) || isChatCompleted(driver)) {
                logLine("===== CHATBOT COMPLETED =====");
                break;
            }

            String question = waitForQuestionByWidget(driver, PER_QUESTION_TIMEOUT_MS);

            if (question == null) {
                sleep(300);
                continue;
            }

            lastQuestion = question;

            System.out.println("\n--- CHATBOT QUESTION ---");
            System.out.println(question);
            logLine("[BOT] " + question);

            try {

                if (hasExceededRetries(question)) {
                    logLine("[SKIP] Retry exceeded");
                    continue;
                }

                // 1️⃣ Radio / Checkbox
                if (handleRadioOrCheckbox(driver, wait)) {
                    logLine("[AUTO] Option selected");
                    continue;
                }

                // 2️⃣ Auto city
                if (autoSelectPreferredCities(driver, wait)) {
                    logLine("[AUTO] City selected");
                    continue;
                }
                // 4️⃣ Auto numeric
                if (isExperienceQuestion(question)) {
                    String ans = autoAnswerExperience(question);
                    System.out.println("[AUTO] " + ans);
                    logLine("[AUTO] " + ans);
                    sendText(driver, wait, ans);
                    continue;
                }

                // 5️⃣ Manual fallback
                System.out.print("Your answer: ");
                String manual = SCANNER.nextLine();
                logLine("[MANUAL] " + manual);
                sendText(driver, wait, manual);

            } catch (StaleElementReferenceException e) {
                logLine("[WARN] DOM refresh");
                sleep(400);
            }
        }
    }

    /* ================= QUESTION HELPERS ================= */

    static boolean isExperienceQuestion(String q) {
        q = q.toLowerCase();
        return q.contains("experience") || q.contains("years") || q.contains("exp");
    }

    static String autoAnswerExperience(String q) {
        q = q.toLowerCase();
        for (var e : EXPERIENCE_MAP.entrySet()) {
            if (!e.getKey().equals("default") && q.contains(e.getKey())) {
                return e.getValue();
            }
        }
        return EXPERIENCE_MAP.get("default");
    }

    private static boolean isResumeQuestion(String q) {
        q = q.toLowerCase();
        return q.contains("resume") || q.contains("cv") || q.contains("upload");
    }

    private static boolean shouldIgnore(String q) {
        q = q.toLowerCase();
        return IGNORE_KEYWORDS.stream().anyMatch(q::contains);
    }

    static boolean isChatCompleted(WebDriver driver) {
        for (int attempt = 0; attempt < 3; attempt++) {
            try {
                List<WebElement> msgs = driver.findElements(
                        By.cssSelector("li.botItem span")
                );
                for (WebElement e : msgs) {
                    String t = e.getText().toLowerCase();
                    if (COMPLETION_KEYWORDS.stream().anyMatch(t::contains)) {
                        return true;
                    }
                }
                return false;
            } catch (StaleElementReferenceException e) {
                sleep(300);
            }
        }
        return false;
    }


    /* ================= RADIO / CHECKBOX ================= */

    static boolean handleRadioOrCheckbox(WebDriver driver, WebDriverWait wait) {

        WebElement container = driver.findElement(
                By.cssSelector("div.chatbot_MessageContainer")
        );

        List<WebElement> radioLabels = container.findElements(
                By.cssSelector("label.ssrc__label")
        );

        if (!radioLabels.isEmpty()) {
            printOptions(radioLabels);
            int choice = askChoice();
            if (choice != -1) radioLabels.get(choice).click();
            clickSave(driver, wait);
            return true;
        }

        List<WebElement> checkLabels = container.findElements(
                By.cssSelector("label.mcc__label")
        );

        if (!checkLabels.isEmpty()) {
            printOptions(checkLabels);
            Set<Integer> choices = askMultipleChoices();
            for (int i : choices) checkLabels.get(i).click();
            clickSave(driver, wait);
            return true;
        }

        return false;
    }

    /* ================= AUTO CITY ================= */

    static boolean autoSelectPreferredCities(WebDriver driver, WebDriverWait wait) {

        List<WebElement> labels = driver.findElements(
                By.cssSelector("label.mcc__label, label.ssrc__label")
        );

        boolean selected = false;

        for (WebElement l : labels) {
            if (PREFERRED_CITIES.contains(l.getText().trim())) {
                l.click();
                System.out.println("[AUTO] Selected city: " + l.getText());
                selected = true;
            }
        }

        if (selected) clickSave(driver, wait);
        return selected;
    }
    static void sendText(WebDriver driver, WebDriverWait wait, String text) {

        WebElement input = wait.until(ExpectedConditions.presenceOfElementLocated(
                By.cssSelector("div.textAreaWrapper div.textArea")
        ));

        JavascriptExecutor js = (JavascriptExecutor) driver;

        js.executeScript(
                "arguments[0].innerText = '';" +
                        "arguments[0].dispatchEvent(new Event('input', { bubbles: true }));",
                input
        );

        js.executeScript(
                "arguments[0].innerText = arguments[1];" +
                        "arguments[0].dispatchEvent(new Event('input', { bubbles: true }));" +
                        "arguments[0].dispatchEvent(new Event('change', { bubbles: true }));",
                input,
                text
        );

        sleep(400);
        clickSave(driver, wait);

        // 🔴 CRITICAL
        awaitingNewQuestion = true;
    }

    /* ================= SAVE ================= */

    private static void clickSave(WebDriver driver, WebDriverWait wait) {

        WebElement sendContainer = driver.findElement(
                By.cssSelector("div.sendMsgbtn_container > div")
        );

        wait.until(d -> !sendContainer.getAttribute("class").contains("disabled"));

        WebElement saveBtn = sendContainer.findElement(
                By.cssSelector("div.sendMsg")
        );

        ((JavascriptExecutor) driver).executeScript(
                "arguments[0].click();", saveBtn
        );
    }

    /* ================= MISC ================= */

    private static boolean isAnyInputWidgetPresent(WebDriver driver) {
        return !driver.findElements(By.cssSelector(
                "label.ssrc__label, label.mcc__label, div.textArea"
        )).isEmpty();
    }

    private static boolean isChatStillOpen(WebDriver driver) {
        return !driver.findElements(
                By.cssSelector("div.chatbot_Drawer.chatbot_right")
        ).isEmpty();
    }

    private static String getLatestBotMessage(WebDriver driver) {
        for (int attempt = 0; attempt < 3; attempt++) {
            try {
                List<WebElement> msgs = driver.findElements(
                        By.cssSelector("li.botItem span")
                );

                if (msgs.isEmpty()) return null;

                return msgs.get(msgs.size() - 1).getText().trim();

            } catch (StaleElementReferenceException e) {
                sleep(300); // DOM re-rendered, retry
            }
        }
        return null;
    }


    private static void printOptions(List<WebElement> labels) {
        for (int i = 0; i < labels.size(); i++) {
            System.out.printf("%d) %s%n", i + 1, labels.get(i).getText());
        }
    }

    private static int askChoice() {
        System.out.print("Select option (Enter to skip): ");
        String s = SCANNER.nextLine();
        if (s.isBlank()) return -1;
        return Integer.parseInt(s) - 1;
    }

    private static Set<Integer> askMultipleChoices() {
        System.out.print("Select options (comma separated): ");
        return Arrays.stream(SCANNER.nextLine().split(","))
                .map(String::trim)
                .filter(x -> !x.isBlank())
                .map(i -> Integer.parseInt(i) - 1)
                .collect(Collectors.toSet());
    }
    private static String waitForQuestionByWidget(WebDriver driver, long timeoutMs) {

        long start = System.currentTimeMillis();
        String lastSeen = null;

        while (System.currentTimeMillis() - start < timeoutMs) {
            try {
                boolean widgetPresent = !driver.findElements(By.cssSelector(
                        "div.singleselect-radiobutton, " +
                                "div.multiselectcheckboxes, " +
                                "div.textAreaWrapper div.textArea"
                )).isEmpty();

                List<WebElement> msgs = driver.findElements(
                        By.cssSelector("li.botItem span")
                );

                if (msgs.isEmpty()) {
                    sleep(200);
                    continue;
                }

                String current = msgs.get(msgs.size() - 1).getText().trim();

                // 🔴 KEY LOGIC
                if (awaitingNewQuestion) {
                    if (!current.equals(lastSeen) && !current.isBlank()) {
                        awaitingNewQuestion = false;
                        return current;
                    }
                } else if (widgetPresent && !current.isBlank()) {
                    return current;
                }

                lastSeen = current;

            } catch (StaleElementReferenceException ignored) {}

            sleep(200);
        }
        return null;
    }


    private static void sleep(long ms) {
        try { Thread.sleep(ms); } catch (InterruptedException ignored) {}
    }
}