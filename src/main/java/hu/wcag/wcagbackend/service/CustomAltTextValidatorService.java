package hu.wcag.wcagbackend.service;

import hu.wcag.wcagbackend.config.WcagConfig;
import hu.wcag.wcagbackend.model.Scan;
import hu.wcag.wcagbackend.model.ScanResult;
import hu.wcag.wcagbackend.model.WcagError;
import hu.wcag.wcagbackend.repository.ScanRepository;
import hu.wcag.wcagbackend.repository.ScanResultRepository;
import org.openqa.selenium.By;
import org.openqa.selenium.WebDriver;
import org.openqa.selenium.WebElement;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;

/*
 * Weboldalon található túl általános képleírások (alt szövegek) ellenőrzése.
 *
 * A Selenium WebDriver segítségével összegyűjti az oldal képeit, majd a WcagConfig konfigurációban
 * meghatározott szövegekkel összehasonlítja az alt attribútumok értékét.
 * Egyezés esetén WCAG hibaként kerül mentésre.
 *
 * Hasonlóságaik miatt a kódrészlet a CustomLinkValidatorService alapján készült. (Így tekinthető részben AI generált kódnak is)
 */
@Service
public class CustomAltTextValidatorService {

    private final WcagConfig wcagConfig;
    private final ScanRepository scanRepository;
    private final ScanResultRepository scanResultRepository;
    private final WcagErrorService wcagErrorService;

    private static final int MAX_ALT_LENGTH = 125;
    private static final List<String> FILE_EXTENSIONS =
            List.of(".jpg", ".jpeg", ".png", ".gif", ".webp", ".svg", ".avif", ".bmp");


    public CustomAltTextValidatorService(WcagConfig wcagConfig,
                                         ScanRepository scanRepository,
                                         ScanResultRepository scanResultRepository,
                                         WcagErrorService wcagErrorService) {
        this.wcagConfig = wcagConfig;
        this.scanRepository = scanRepository;
        this.scanResultRepository = scanResultRepository;
        this.wcagErrorService = wcagErrorService;
    }

    /*
     * Az oldalon található képek alt szövegének ellenőrzése
     *
     * Kigyűjti a képeket, azután a konfigurációban meghatározott szövegeket összehasonlítja az alt attribútumokkal.
     * Egyezés esetén WCAG hibaként mentésre kerül az adott elem.
     */
    public void validateAltTexts(Long scanId, WebDriver webDriver) {
        List<WebElement> images = webDriver.findElements(By.cssSelector("img[alt]"));
        List<ScanResult> toSave = new ArrayList<>();

        Scan scan = null;
        WcagError altError = null;

        for (WebElement image : images) {
            String altText = image.getAttribute("alt");
            if (altText == null) {
                continue;
            }
            altText = altText.trim().toLowerCase();

            if (altText.isEmpty()) {
                continue;
            }

            String problem = findProblem(altText);
            if (problem != null) {
                if (scan == null) {
                    scan = scanRepository.findById(scanId)
                            .orElseThrow(() -> new RuntimeException("Scan not found with id: " + scanId));
                    /*
                     * A hiba adatai mesterséges intelligencia által lettek létrehozva.
                     */
                    altError = wcagErrorService.getOrCreateError(
                            "CUSTOM-VAGUE-ALT",
                            "Vague image alt text",
                            "The alternative text of the image does not describe the content or purpose of the image.",
                            "wcag111"
                    );
                }

                ScanResult scanResult = new ScanResult();
                scanResult.setScan(scan);
                scanResult.setHtmlElement(image.getAttribute("outerHTML"));
                scanResult.setTargetSelector(generateCssSelector(image));
                scanResult.setErrorLevel("MODERATE");
                scanResult.setWcagError(altError);
                scanResult.setFailureSummary(problem);
                scanResult.setAiSuggestion(null);

                toSave.add(scanResult);
            }
        }
        scanResultRepository.saveAll(toSave);
    }

    /*
     * Megmondja, mi a baj az alt szöveggel. Megfelelő alt szöveg esetén null-t ad vissza.
     */
    private String findProblem(String altText) {
        String normalized = altText.toLowerCase();

        if (wcagConfig.getVagueAltTexts().contains(normalized)) {
            return "The text is too general: \"" + altText + "\"";
        }

        for (String extension : FILE_EXTENSIONS) {
            if (normalized.endsWith(extension)) {
                return "The text below appears to be a filename: \"" + altText + "\"";
            }
        }

        if (altText.length() > MAX_ALT_LENGTH) {
            return "The alt text is too long (" + altText.length() + " characters, the recommended maximum "
                    + MAX_ALT_LENGTH + ")";
        }

        return null;
    }

    /*
     * CSS szelektor előállítása a megadott HTML elemhez.
     *
     * Elsődlegesen az elem ID-ja alapján, ennek hiányában az osztályneveket, végül pedig az adott elem típusát adja vissza.
     *
     * Felhasznált forrás: https://stackoverflow.com/questions/30716637/quickly-get-class-attribute-of-every-webelement-with-selenium-in-java
     */
    private String generateCssSelector(WebElement element) {
        String id = element.getAttribute("id");
        if (id != null && !id.isEmpty()) {
            return "#" + id;
        }
        String className = element.getAttribute("class");
        if (className != null && !className.isEmpty()) {
            return "img." + className.trim().replaceAll("\\s+", ".");
        }
        return "img";
    }
}
