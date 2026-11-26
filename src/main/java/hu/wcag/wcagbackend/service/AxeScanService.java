package hu.wcag.wcagbackend.service;

import com.deque.html.axecore.results.CheckedNode;
import com.deque.html.axecore.results.Results;
import com.deque.html.axecore.results.Rule;
import com.deque.html.axecore.selenium.AxeBuilder;
import hu.wcag.wcagbackend.model.Scan;
import hu.wcag.wcagbackend.model.ScanResult;
import hu.wcag.wcagbackend.model.WcagError;
import hu.wcag.wcagbackend.types.Status;
import org.openqa.selenium.WebDriver;
import org.openqa.selenium.chrome.ChromeDriver;
import org.openqa.selenium.chrome.ChromeOptions;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

/*
* A weboldalak automatizált WCAG, valamint egyedi vizsgálatainak végrehajtása és az eredmények feldolgozása.
*
* Felhasznált források:
*   https://www.linkedin.com/pulse/automated-tests-accessibility-axe-core-selenium-java-yesica-acha
*   https://medium.com/@sapna.pathan/axe-tool-for-accessibility-testing-with-selenium-webdriver-using-java-e7a74a379ca7
*   https://www.justanswer.com/computer-programming/mg0tu-trying-implement-accessibility-using-axe-core.html
*/
@Service
public class AxeScanService {

    private static final Logger logger = LoggerFactory.getLogger(AxeScanService.class);

    private final ScanService scanService;
    private final ScanResultService scanResultService;
    private final WcagErrorService wcagErrorService;
    private final CustomLinkValidatorService linkValidatorService;
    private final CustomAltTextValidatorService altTextValidatorService;

    public AxeScanService(ScanService scanService,
                          ScanResultService scanResultService,
                          WcagErrorService wcagErrorService,
                          CustomLinkValidatorService linkValidatorService,
                          CustomAltTextValidatorService altTextValidatorService){
        this.scanService = scanService;
        this.scanResultService = scanResultService;
        this.wcagErrorService = wcagErrorService;
        this.linkValidatorService = linkValidatorService;
        this.altTextValidatorService = altTextValidatorService;
    }

    /*
    * A bejelentkezett felhasználó által megadott weboldal aszinkron ellenőrzését végzi.
    *
    * Selenium WebDriver és az axe-core segítségével a felhasználók által nem látott úgynevezett headless böngészőben végrehajtja az akadálymentességi ellenőrzéseket.
    * Az axe-core által talált hibákat elmenti utána pedig lefuttatja az egyedi ellenőrzéseket (Színkontraszt mérés, túl általános link szövegek kiszűrése).
    * A vizsgálati folyamat végén frissíti a szkennelés állapotát.
    *
    * Mesterséges intelligenciával módosított kódrészlet, a módosítások a felhasznált források és a projekt követeményei alapján történtek.
    */
    @Async
    public void runScan(Long scanId){
        long scanStart = System.currentTimeMillis();
        Scan scan = scanService.getScanById(scanId);
        String websiteURL = scan.getWebsite().getUrl();

        scanService.updateScanStatus(scanId, Status.IN_PROGRESS);

        ChromeOptions options = new ChromeOptions();
        options.addArguments("--headless=new");
        options.addArguments("--disable-gpu");
        options.addArguments("--disable-dev-shm-usage");
        options.addArguments("--no-sandbox");

        WebDriver driver = null;

        try{
            driver = new ChromeDriver(options);
            driver.get(websiteURL);

            AxeBuilder builder = new AxeBuilder();
            Results results = builder.analyze(driver);

            List<ScanResult> scanResultsToSave = new ArrayList<>();
            for (Rule violation : results.getViolations()) {
                String wcagTags = "";
                if (violation.getTags() != null) {
                    wcagTags = violation.getTags().stream()
                            .filter(tag -> tag.startsWith("wcag"))
                            .collect(Collectors.joining(", "));
                }

                WcagError wcagError = wcagErrorService.getOrCreateError(
                        violation.getId(),
                        violation.getHelp() != null ? violation.getHelp() : violation.getId(),
                        violation.getDescription(),
                        wcagTags
                );

                if (violation.getNodes() != null) {
                    for (CheckedNode node : violation.getNodes()) {
                        String htmlSnippet = node.getHtml() != null ? node.getHtml() : "";
                        String targetSelector = node.getTarget() != null ? node.getTarget().toString() : "";

                        ScanResult scanResult = new ScanResult();
                        scanResult.setScan(scan);
                        scanResult.setWcagError(wcagError);
                        scanResult.setTargetSelector(targetSelector);
                        scanResult.setHtmlElement(htmlSnippet);
                        scanResult.setFailureSummary(node.getFailureSummary());
                        if (violation.getImpact() != null) {
                            scanResult.setErrorLevel(violation.getImpact().toUpperCase());
                        } else {
                            scanResult.setErrorLevel("UNKNOWN");
                        }

                        scanResultsToSave.add(scanResult);
                    }
                }
            }
            scanResultService.saveAllResults(scanResultsToSave);
            linkValidatorService.validateVagueLinks(scanId, driver);
            altTextValidatorService.validateAltTexts(scanId, driver);
            scanService.updateScanStatus(scanId, Status.COMPLETED);
            logger.info("A szkennelés sikeresen befejeződött (scanId: {})", scanId);
        }catch (Exception e){
            logger.error("Hiba történt a szkennelés során (scanId: {}): {}", scanId, e.getMessage(), e);
            scanService.updateScanStatus(scanId, Status.ABORTED);
        }finally {
            if (driver != null){
                driver.quit();
            }
        }

    }
}
