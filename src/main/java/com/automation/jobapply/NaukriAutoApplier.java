package com.automation.jobapply;

import io.github.bonigarcia.wdm.WebDriverManager;
import org.openqa.selenium.*;
import org.openqa.selenium.chrome.ChromeDriver;
import org.openqa.selenium.chrome.ChromeOptions;
import org.openqa.selenium.support.ui.ExpectedConditions;
import org.openqa.selenium.support.ui.WebDriverWait;

import java.io.IOException;
import java.io.InputStream;
import java.time.Duration;
import java.util.List;
import java.util.Properties;
import com.automation.jobapply.ChatBotHandler;
public class NaukriAutoApplier {

    private static final String LOGIN_URL = "https://www.naukri.com/nlogin/login";
    private static final String SEARCH_URL = "https://www.naukri.com/";

    public static void main(String[] args) throws IOException {

        Properties properties = new Properties();

        InputStream inputStream =
                NaukriAutoApplier.class
                        .getClassLoader()
                        .getResourceAsStream("config.properties");

        if (inputStream == null) {
            throw new RuntimeException("config.properties not found in resources");
        }

        properties.load(inputStream);

        String username = properties.getProperty("USERNAME");

        String password = properties.getProperty("PASSWORD");

        String keyword = properties.getProperty("KEYWORD");

        String location = properties.getProperty("LOCATION");

        int maxJobs = Integer.parseInt(properties.getProperty("MAXJOBS")) ;

        //System.out.println(username+password+keyword+location);
        WebDriverManager.chromedriver().setup();

        ChromeOptions options = new ChromeOptions();
        // Uncomment to run without opening a browser window:
        // options.addArguments("--headless=new");
        options.addArguments("--start-maximized");

        WebDriver driver = new ChromeDriver(options);
        WebDriverWait wait = new WebDriverWait(driver, Duration.ofSeconds(3));

        try {
            login(driver, wait, username, password);
            searchJobs(driver, wait, keyword, location);
            autoApply(driver, wait, maxJobs);
        } catch (Exception e) {
            System.err.println("Error during automation: " + e.getMessage());
            e.printStackTrace();
        } finally {
            driver.quit();
        }
    }

    private static void login(WebDriver driver, WebDriverWait wait,
                              String username, String password) {
        driver.get(LOGIN_URL);

        // NOTE: You MUST inspect the page to confirm these locators.
        // Right click → Inspect the username/password fields & login button.
        WebElement emailInput = wait.until(
                ExpectedConditions.visibilityOfElementLocated(
                        By.id("usernameField")       // <- update if different
                )
        );

        WebElement passwordInput = driver.findElement(
                By.id("passwordField")             // <- update if different
        );

        emailInput.clear();
        emailInput.sendKeys(username);

        passwordInput.clear();
        passwordInput.sendKeys(password);

        WebElement loginButton = driver.findElement(
                By.cssSelector("button[type='submit']") // <- refine if needed
        );
        loginButton.click();

        // Wait for login to complete – e.g., profile icon or redirect
        wait.until(ExpectedConditions.urlContains("naukri.com"));
        System.out.println("Logged in successfully (hopefully).");
    }

    private static void searchJobs(WebDriver driver, WebDriverWait wait,
                                   String keyword, String location) {

        driver.get(SEARCH_URL);

        // 1. Wait for the search bar to appear
        wait.until(ExpectedConditions.visibilityOfElementLocated(
                By.cssSelector("div.nI-gNb-search-bar")
        ));

        // 2. Click on the placeholder (or icon) to activate the inputs
        try {
            WebElement placeholder = wait.until(
                    ExpectedConditions.elementToBeClickable(
                            By.cssSelector("span.nI-gNb-sb__placeholder")
                    )
            );
            placeholder.click();
        } catch (TimeoutException e) {
            // Fallback: click the search icon if placeholder not clickable
            WebElement iconButton = wait.until(
                    ExpectedConditions.elementToBeClickable(
                            By.cssSelector("button.nI-gNb-sb__icon-wrapper")
                    )
            );
            iconButton.click();
        }

        // 3. Now the inputs should be active; locate them

        // Use placeholder attribute for extra safety
        WebElement keywordInput = wait.until(
                ExpectedConditions.visibilityOfElementLocated(
                        By.cssSelector("div.nI-gNb-sb__keywords input.suggestor-input[placeholder='Enter keyword / designation / companies']")
                )
        );

        WebElement locationInput = wait.until(
                ExpectedConditions.visibilityOfElementLocated(
                        By.cssSelector("div.nI-gNb-sb__locations input.suggestor-input[placeholder='Enter location']")
                )
        );

        // 4. Clear and type keyword
        keywordInput.click();
        keywordInput.sendKeys(Keys.chord(Keys.CONTROL, "a")); // select all
        keywordInput.sendKeys(Keys.DELETE);
        keywordInput.sendKeys(keyword);

        // 5. Clear and type location
        locationInput.click();
        locationInput.sendKeys(Keys.chord(Keys.CONTROL, "a"));
        locationInput.sendKeys(Keys.DELETE);
        locationInput.sendKeys(location);

        // 6. Click the search button
        WebElement searchBtn = wait.until(
                ExpectedConditions.elementToBeClickable(
                        By.cssSelector("button.nI-gNb-sb__icon-wrapper")
                )
        );
        searchBtn.click();

        // 7. Wait for job results to load
        wait.until(ExpectedConditions.presenceOfElementLocated(
                By.cssSelector("div.srp-jobtuple-wrapper[data-job-id]")
        ));

        System.out.println("Search results loaded.");
    }

    private static void autoApply(WebDriver driver, WebDriverWait wait, int maxJobs) {

        // Wait until at least one job tuple wrapper is present
        wait.until(ExpectedConditions.presenceOfElementLocated(
                By.cssSelector("div.srp-jobtuple-wrapper[data-job-id]")
        ));

        List<WebElement> jobCards = driver.findElements(
                By.cssSelector("div.srp-jobtuple-wrapper[data-job-id]")
        );

        System.out.println("Found " + jobCards.size() + " job cards.");

        int appliedCount = 0;

        for (int i = 0; i < jobCards.size() && appliedCount < maxJobs; i++) {
            WebElement jobWrapper = jobCards.get(i);

            try {
                // Scroll into view
                ((JavascriptExecutor) driver).executeScript(
                        "arguments[0].scrollIntoView({block: 'center'});", jobWrapper
                );

                WebElement jobCard = jobWrapper.findElement(
                        By.cssSelector("div.cust-job-tuple.sjw__tuple")
                );

                boolean appliedThisJob = false;

                // 1️⃣ Try inline "Apply" button (exact text match)
                List<WebElement> applyButtonsInsideCard = jobCard.findElements(
                        By.xpath(
                                ".//a[normalize-space(text())='Apply']" +
                                        " | .//button[normalize-space(text())='Apply']"
                        )
                );

                if (!applyButtonsInsideCard.isEmpty()) {
                    WebElement applyButton = applyButtonsInsideCard.get(0);
                    applyButton.click();
                    System.out.println("Clicked inline 'Apply' on job #" + (i + 1));
                    appliedThisJob = true;
                    Thread.sleep(2000);
                } else {
                    // 2️⃣ Open job details page and try there
                    WebElement titleLink = jobCard.findElement(
                            By.cssSelector("h2 a.title")
                    );

                    String originalWindow = driver.getWindowHandle();
                    int initialWindowCount = driver.getWindowHandles().size();

                    titleLink.click();
                    System.out.println("Opened job details for job #" + (i + 1));

                    // Wait for new tab/window if it opens in one
                    wait.until(drv -> drv.getWindowHandles().size() > initialWindowCount);

                    // Switch to the new window/tab
                    String detailsHandle = originalWindow;
                    for (String handle : driver.getWindowHandles()) {
                        if (!handle.equals(originalWindow)) {
                            detailsHandle = handle;
                            break;
                        }
                    }
                    driver.switchTo().window(detailsHandle);

                    try {
                        // ❗ Only click buttons/links with text EXACTLY "Apply"
                        WebElement applyButtonOnDetails = wait.until(
                                ExpectedConditions.elementToBeClickable(
                                        By.xpath(
                                                "//a[normalize-space(text())='Apply']" +
                                                        " | //button[normalize-space(text())='Apply']"
                                        )
                                )
                        );

                        applyButtonOnDetails.click();
                        System.out.println("Clicked 'Apply' on job details page for job #" + (i + 1));
                        appliedThisJob = true;
                        ChatbotStateMachine fsm = new ChatbotStateMachine(driver);
                        fsm.start();

                        /* Wait until chatbot completes or times out */
                        fsm.getCompletionFuture().join();
                        Thread.sleep(3000);

                    } catch (org.openqa.selenium.TimeoutException te) {
                        // ⛔ No plain "Apply" button found, skip this job
                        System.out.println("No plain 'Apply' button on details page for job #" + (i + 1) + ", skipping.");
                    } finally {
                        // Close details tab and return to original window
                        driver.close();
                        driver.switchTo().window(originalWindow);
                    }
                }

                if (appliedThisJob) {
                    appliedCount++;
                }

            } catch (NoSuchElementException e) {
                System.out.println("Job #" + (i + 1) + ": required elements not found -> " + e.getMessage());
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            } catch (Exception e) {
                System.out.println("Job #" + (i + 1) + ": unexpected error -> " + e.getMessage());
            }
        }

        System.out.println("Finished. Applied to " + appliedCount + " jobs.");
    }

}
