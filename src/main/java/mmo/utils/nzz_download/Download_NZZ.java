/**
 * Copyright © 2024-2026 by Michael Moser
 * Released under GPL V3 or later
 *
 * @author mmo / Michael Moser / 17732576+mmoser18@users.noreply.github.com
 */

package mmo.utils.nzz_download;

import lombok.ToString;
import lombok.extern.slf4j.Slf4j;

import java.awt.Desktop;
import java.io.File;
import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.text.SimpleDateFormat;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.function.Function;

import org.apache.commons.cli.CommandLine;
import org.apache.commons.cli.CommandLineParser;
import org.apache.commons.cli.DefaultParser;
import org.apache.commons.cli.help.HelpFormatter;
import org.apache.commons.cli.Option;
import org.apache.commons.cli.Options;
import org.openqa.selenium.By;
import org.openqa.selenium.JavascriptExecutor;
import org.openqa.selenium.WebDriver;
import org.openqa.selenium.WebElement;
import org.openqa.selenium.WindowType;
import org.openqa.selenium.chrome.ChromeDriver;
import org.openqa.selenium.chrome.ChromeOptions;
import org.openqa.selenium.support.ui.ExpectedConditions;
import org.openqa.selenium.support.ui.WebDriverWait;



@Slf4j
@ToString
public class Download_NZZ
{
	private final static int DownloadMaxWait = 90; // [seconds] max. completion wait time before a download is considered failed
	private final static int AppearanceDefaultWait = 5; // [seconds]
	private final static String DefaultDownloadPath = (System.getProperty("os.name").startsWith("Windows")
	                                                  ? System.getProperty("user.home", "U:") // assuming "U:" points to user's home directory
	                                                  : "~") // for *ix and Mac
	                                                  + File.separator + "Downloads";

	private final static String baseUrl = "https://epaper.nzz.ch/storefront/6";
	private final static String DownloadFileName = "Gesamtausgabe_Neue_Zürcher_Zeitung_%s.pdf"; // %s: Datum in <DateFormat>
	private final static String DateFormat = "yyyy-MM-dd";
	private final static String TempDirName = "NZZ_Downloads";
	private final static String DownloadDirPath = DefaultDownloadPath + File.separator + TempDirName;

	private final static int WaitInterval = 500; // intervall for rechecks while waiting for an element
	private final static int WaitSlowdown = 500; // arbitrary pauses along the way to counter slow website response
	private final static int WaitDownload = 1000; // pauses while waiting for download

	// populated via processCommandLine():
	private String usr;
	private String pwd;
	private String downloadPath = DownloadDirPath;
	private String targetPath;
	private boolean debug;

	// populated via setupBrowser():
	private WebDriver driver;


	@SuppressWarnings("removal")
	@Override
	protected void finalize() throws Throwable {
		closeBrowser();
		super.finalize();
	}

	void setUpBrowser() throws Exception {
		log.info("setUpBrowser.");

		// prepare download location:
		final File file = new File(DownloadDirPath);
		if (!file.exists()) {
			if (!file.mkdirs()) {
				throw new Exception("Not able to create temp. download directory '" + DownloadDirPath + "'");
			}
		}
		if (!file.isDirectory() || !file.canRead()) {
			throw new Exception("Temp. download directory '" + DownloadDirPath + "' is not a directory or not readable.");
		}
		if (!debug) {
			file.deleteOnExit();
		}

		// Initialize ChromeDriver:
		ChromeOptions chromeOptions = new ChromeOptions();
		// found this "https://medium.com/@akshayshinde7289/how-to-download-pdf-file-in-chrome-using-selenium-6a717ced483b"
		// to disable the built-in PDF previewer:
		HashMap<String, Object> chromeOptionsMap = new HashMap<String, Object>();
		chromeOptionsMap.put("download.default_directory", DownloadDirPath);
		chromeOptionsMap.put("plugins.plugins_disabled", new String[] { "Chrome PDF Viewer" });
		chromeOptionsMap.put("plugins.always_open_pdf_externally", true);
		chromeOptions.setExperimentalOption("prefs", chromeOptionsMap);
		// chromeOptions.addArguments("--remote-allow-origins=*");

		// Create ChromeDriver.
		driver = new ChromeDriver(chromeOptions);

		// Navigate to the website.
		log.info("navigating to '" + baseUrl + "':");
		driver.get(baseUrl);
	}

	void getRidOfCookieGarbage() throws Exception {
		// first popup: "We use Cookies and similar technologies..."
		WebElement dataProtectionBlaBla = waitForAppearanceByClass("cmpboxWelcomeGDPR", 3);
		if (dataProtectionBlaBla != null) {
			// Selection: "Detailed preferences:"
			WebElement detailedPreferences = waitForAppearanceByClass("cmptxt_btn_settings", 1);
			if (detailedPreferences != null) {
				log.info("Clicking '{}'", detailedPreferences.getText());
				detailedPreferences.click();
				// Selection: "Reject all"
				WebElement rejectAll = waitForAppearanceByClass("cmpboxbtnreject", 1);
				if (rejectAll != null) {
					log.info("Clicking '{}'", rejectAll.getText());
					rejectAll.click();
				}
			}
		} else {
			log.info("No data protection nuissance detected.");
		}
	}

	void login() throws Exception {
		WebElement loginButton = waitForAppearanceByClass("fup-s-menu-login", 10);
		log.debug("loginButton=" + loginButton);
		if (loginButton!= null && loginButton.isDisplayed()) { // we are not logged-in, yet.
			log.info("\"Anmelden\" is displayed - logging in:");
			loginButton.click();
			WebDriver frameDriver = findIFrame((iframeElement) -> {
				String name = iframeElement.getDomAttribute("name");
				String id = iframeElement.getDomAttribute("id");
				log.trace("checking iframe-name: '" + name + "' - id: '" + id + "'");
				return id != null && id.startsWith("piano-id-");
			});
			if (frameDriver != null) {
				WebElement loginUsr = waitForAppearance(By.xpath("//input[@name='email']"), 10);
				// WebElement loginUsr = waitForAppearanceByName("email", 10);
				if (loginUsr == null) {
					throw new Exception("email entry-field not found");
				}
				// filling out the login form:
				Thread.sleep(WaitSlowdown); // had to introduce this since the page reacted slowly and swallowed some of the entry...
				log.info("entering user-id: '{}'", usr);
				typeSlowly(loginUsr, usr); // the input was only partially accepted when typing full speed... ||-(

				WebElement weiterButton = waitForAppearanceByClass("prime", 1);
				if (weiterButton != null) {
					weiterButton.click();
					Thread.sleep(WaitSlowdown);
				} else {
					log.info("No button 'Weiter' found.");
				}

				WebElement loginPwd = waitForAppearance(By.xpath("//input[@type='password']"), 5);
				if (loginPwd == null) {
					throw new Exception("password entry-field not found");
				}
				log.info("entering password: '{}'", pwd);
				typeSlowly(loginPwd, pwd); // the input was only partially accepted when typing full speed... ||-(
				Thread.sleep(WaitSlowdown);

				WebElement anmeldenButton = waitForAppearance(By.className("prime"), 2);
				if (anmeldenButton == null) {
					throw new Exception("Anmelden-button not found");
				}
				log.info("clicking '{}':", anmeldenButton);
				anmeldenButton.click();
				log.info("we should be logged-in now...");
			} else {
				throw new Exception("expected iframe for login credentials not found");
			}
		} else {
			log.info("'Anmelden' is NOT displayed - assuming that we already logged in.");
		}
		driver.switchTo().defaultContent();
	}

	private WebDriver findIFrame(Function<WebElement, Boolean> condition) throws InterruptedException {
		for (int nrAttempts = 0; nrAttempts < 1000; nrAttempts++) {
			log.info("waiting for iframe 'piano-id-xyz' ({})...", nrAttempts);
			Thread.sleep(1000);

			// the login-panel is an iframe - so we first need to find the correct one,
			// i.e. the one whose name starts with "piano-id-":
			//finding all the web elements using iframe tag
			List<WebElement> iframeElements = driver.findElements(By.tagName("iframe"));
			if (iframeElements != null && !iframeElements.isEmpty()) {
				log.debug(iframeElements.size() + " iframes found:");
				for (int i = 0; i < iframeElements.size(); i++) {
					WebElement iframeElement = iframeElements.get(i);
					if (condition.apply(iframeElement)) {
						log.info("iframe for credentials entry found: '" + iframeElement.getDomAttribute("id") + "'");
						WebDriver frameDriver = driver.switchTo().frame(i);
						// WebDriver frameDriver = driver.switchTo().frame(iframeElement);
						return frameDriver;
					}
				}
			} else {
				log.debug("No iframes found.");
			}
		}
	  	return null;
	}

	/**
	 * Had to introduce this since some input fields constantly swallowed characters when typing full speed... ||-(
	 */
	void typeSlowly(final WebElement inputField, final String textToType) throws InterruptedException {
		for (int i = 0; i < textToType.length(); i++) {
			final StringBuffer sb = new StringBuffer();
			sb.append(textToType.charAt(i));
			inputField.sendKeys(sb.toString());
			Thread.sleep(10);
		}
	}

	/*
	 * Newly the download file gets some random names which we first need to figure out.
	 * Found here: https://stackoverflow.com/questions/34548041/selenium-give-file-name-when-downloading
	 */
	File waitUntilDownloadCompletes(final File downloadFile) throws Exception {
		log.info("downloading to '{}':", downloadFile);
		// Store the current window handle
		final String mainWindow = driver.getWindowHandle();
		log.trace("currently on: title: '{}' / handle: '{}'", driver.getTitle(), driver.getWindowHandle());

		try {
			log.trace("handles are: '{}'", driver.getWindowHandles());
			// open a new tab:
			driver.switchTo().newWindow(WindowType.TAB);
			int nrAttempts = 0;
			while (driver.getWindowHandles().size() < 2) {
				if (++nrAttempts > 3) {
					throw new Exception(String.format("Opening of new Tab did not complete in '%d' seconds - aborted.", nrAttempts));
				}
			}
			log.trace("handles2 are: '{}'", driver.getWindowHandles());
			driver.switchTo().window((String)driver.getWindowHandles().toArray()[1]);
			log.trace("currently on: title: '{}' / handle: '{}'", driver.getTitle(), driver.getWindowHandle());

			// navigate to chrome downloads in that new tab:
			driver.get("chrome://downloads");

			JavascriptExecutor js = (JavascriptExecutor)driver;
			// wait until the file is downloaded:
			final String baseQuery = "return document.querySelector('downloads-manager').shadowRoot.querySelector('#downloadsList downloads-item')";
			final String query = baseQuery + ".shadowRoot.querySelector('div#content #fileLink')";
			try {
				// get the latest downloaded file's name:
				nrAttempts = 0;
				String fileName = null;
				while (++nrAttempts < DownloadMaxWait) {
					try {
						fileName = (String)js.executeScript(query + ".title"); // get the latest downloaded file's name
						if (fileName != null) {
							break;
						}
					} catch (Exception ex) {
						if (ex.getMessage().contains("Cannot read properties of null (reading 'shadowRoot')")) { // this one is expected while the download is not complete, yet
							log.trace("expected exception: " + ex.getMessage());
						} else {
							log.error(String.format("Exception %s: %s", ex.getClass(), ex.getMessage()), ex);
						}
					}
					log.info("waiting ({})...", nrAttempts);
					Thread.sleep(WaitDownload);
				}
				log.info("downloaded file: '" + fileName + "'");
				// String downloadURL = (String)js.executeScript(query + ".href"); // get the latest downloaded file's URL
				// log.trace("download URL: '" + downloadURL + "'");
				if (fileName == null || fileName.isBlank()) {
					throw new Exception("Download of PDF-file failed.");
				}

				final String fullDownloadFileName = DownloadDirPath + File.separator + fileName;
				final File downloadedFile = new File(fullDownloadFileName);

				nrAttempts = 0;
				while (++nrAttempts < DownloadMaxWait) {
					if (downloadedFile.exists() && downloadedFile.canRead()) {
						break;
					}
					log.info("waiting for '{}' ({})...", fullDownloadFileName, nrAttempts);
					Thread.sleep(1000);
				}
				if (nrAttempts >= DownloadMaxWait) {
					throw new Exception("Expected a readable file '" + downloadedFile.getAbsolutePath() + "' but didn't find such!?");
				}
				log.info("downloaded '{}':", downloadedFile.getAbsolutePath());

// oddly the names are now correct again (for some time they were numeric monsters simmilar to UUIDs).
//				// rename the downloaded file, i.e. give it back a reasonable, speaking name:
//				if (!downloadFile.getAbsolutePath().equals(downloadedFile.getAbsolutePath())) {
//					if (downloadFile.exists()) { // just in case it exists from an earlier but failed runs
//						log.info("deleting '{}':", downloadFile);
//						downloadFile.delete();
//					}
//					log.info("renaming '{}' to '{}':", downloadedFile.getAbsolutePath(), downloadFile);
//					downloadedFile.renameTo(downloadFile);
//				}
				return downloadedFile;
			} catch (Exception ex) {
				log.info("Exception " + ex.getMessage());
				throw ex;
			}
		// we don't catch any exception - rather the program will terminate
		} finally {
			// close the downloads tab2
			driver.close();
			// switch back to main window
			driver.switchTo().window(mainWindow);
		}
	}

	void downloadEPaper() throws Exception {
		try {
			String downloadName = String.format(DownloadFileName, new SimpleDateFormat(DateFormat).format(Date.from(Instant.now())));
			log.info("looking for issue: '" + downloadName + "'");

			String downloadFullName = downloadPath + (downloadPath.endsWith(File.separator) ? "" : File.separator) + downloadName;
			File downloadFile = new File(downloadFullName);
			if (downloadFile.exists()) {
				downloadFile.delete();
			}
			// it often takes forever and a day until the login-panel has disappeared
			Thread.sleep(5000);
			WebElement downloadButton = waitForAppearanceByClass("download", 30);
			if (downloadButton != null) {
				Thread.sleep(5000); // it typically takes several seconds until that button gets visible and active:
				new WebDriverWait(driver, Duration.ofSeconds(30)).until(ExpectedConditions.elementToBeClickable(downloadButton));
				log.info("Clicking '{}'", downloadButton.getText());
				downloadButton.click(); // Note: this immediately starts downloading the file to the download folder (i.e. without asking for a destination where to save it)!
			} else {
				throw new Exception("download-button not found");
			}

			final File downloadedFile = waitUntilDownloadCompletes(downloadFile);
			// Note that the names of downloadFile and download*ed*File may differ!

			if (downloadedFile.exists() && downloadedFile.canRead()) {
				if (targetPath == null || targetPath.equals(downloadPath)) {
					log.debug("Downloaded file is already in target folder.");
					showLocalURL(downloadedFile);
				} else { // move the downloaded file to the target destination:
					log.info("target path is: '{}'", targetPath);
					String targetFullPath = targetPath + (targetPath.endsWith(File.separator) ? "" : File.separator) + downloadedFile.getName();
					File targetFile = new File(targetFullPath);
					log.info("full target name is: '{}'", targetFullPath);
					// if target exists already: delete it:
					if (targetFile.exists()) {
						log.info("deleting prior existing file '{}':", targetFile);
						if (targetFile.delete()) {
							log.info("prior existing file deleted.");
						} else {
							log.warn("unabled to delete prior existing file '{}' - the following move will likely fail:", targetFile);
						}
					}
					log.info("moving the downloaded file '{}' to the target destination '{}':", downloadedFile, targetFile);
					if (downloadedFile.renameTo(targetFile)) {
						log.info("done.");
						showLocalURL(targetFile);
					} else {
						log.error("Failed to move the downloaded file '{}' to the target destination '{}' - file remains in download folder", downloadFile, targetFile);
					}
				}
			} else {
				log.error("downloaded file '{}' not found!", downloadedFile);
			}
		} finally {
			driver.navigate().back(); // go back to the issue list page in preparation for possible further downloads)
		}
	}

	private String showLocalURL(File file) throws IOException, URISyntaxException {
		String url = "file:///" + file.getCanonicalPath().replace('\\', '/').replace(" ", "%20");
		log.info("To open issue go to '" + url + "'.");
		Desktop.getDesktop().browse(new URI(url));
		return url;
	}

	void closeBrowser() {
		log.info("closeBrowser.");
		if (driver != null) { // terminate the browser.
			try {
				if (!debug) {
					driver.quit();
				}
			} catch (Exception ex) {
				log.error("closing/quitting driver threw an exception: " + ex.getMessage());
				// ignore - we were only trying to gracefully shut down anyway...
			}
			driver = null;
		}
	}

	WebElement waitForAppearanceByClass(String className) throws Exception {
		return waitForAppearanceByClass(className, AppearanceDefaultWait);
	}
	WebElement waitForAppearanceByClass(String className, int waitMaxSeconds) throws Exception {
		return waitForAppearance(By.className(className), waitMaxSeconds);
	}

	WebElement waitForAppearanceByName(String name, int waitMaxSeconds) throws Exception {
		return waitForAppearance(By.name(name), waitMaxSeconds);
	}

	WebElement waitForAppearance(By by, int waitMaxSeconds) throws Exception {
		log.info("waiting for appearance of element '{}'", by);
		List<WebElement> elems = null;
		WebElement expectedElem = null;
		int nrAttempts = 0;
		do {
			elems = driver.findElements(by);
			if (elems.size() > 0 && (expectedElem = elems.getFirst()).isDisplayed()/* && expectedElem.isEnabled()*/) {
				break;
			}
			if (nrAttempts++ >= (waitMaxSeconds * 1000 / WaitInterval)) {
				log.info("no element '" + by + "' found within " + waitMaxSeconds + " seconds");
				return null;
			}
			log.info("waiting ({})...", nrAttempts);
			Thread.sleep(WaitInterval);
		} while (true);
		return expectedElem;
	}

	private void processCommandLine(CommandLine line, Options options) throws Exception {
		for (Option opt: line.getOptions()) {
			log.info("option {}: '{}'", (char)opt.getId(), opt.getValue());
			switch (opt.getId()) {
			case 'u':
				this.usr = opt.getValue();
				break;
			case 'p':
				this.pwd = opt.getValue();
				break;
			case 'd':
				this.downloadPath = opt.getValue().replace('/', File.separatorChar);
				if (this.downloadPath.endsWith("\"")) { // for some odd reason the trailing quote from the cmd-file makes in into the argument ||-(
					this.downloadPath = this.downloadPath.substring(0, this.downloadPath.length()-1);
				}
				break;
			case 't':
				this.targetPath = opt.getValue().replace('/', File.separatorChar);
				if (this.targetPath.endsWith("\"")) { // for some odd reason the trailing quote from the cmd-file makes in into the argument ||-(
					this.targetPath = this.targetPath.substring(0, this.targetPath.length()-1);
				}
				break;
			case 'x':
				this.debug = !this.debug;
				break;
			default:
				log.error("Unexpected option: '{}' - ignored.");
				usage(options, -4);
			}
		}
		if (this.usr == null || this.pwd == null || line.getArgList().size() > 0) {
			usage(options, -5);
		}
	}

	private static void usage(Options options, int exitCode) {
		// automatically generate the help statement
		HelpFormatter formatter = HelpFormatter.builder().get();
		try {
			formatter.printHelp( "java -jar <jar.file> { <options> }.\n\n", "download from NZZ newspaper", options, null, true);
		} catch (Exception ex) {
			log.error("Error printing usage", ex);
		}

		if (exitCode != 0) {
			System.exit(exitCode);
		}
	}

	private static Options createOptions() {
		final Options options = new Options();
		options.addRequiredOption("u", "username", true, "user-id for login to NZZ website [required]");
		options.addRequiredOption("p", "password", true, "password for login to NZZ website [required]");
		options.addOption("d", "download-folder", true, "download-folder [optional - default: '" + DownloadDirPath + "']");
		options.addOption("t", "target-folder", true, "target-folder [optional - default: same as download-folder]");
		options.addOption("x", "debug", true, "toggle debug mode (do not delete temp. files at exit, etc.)");
		return options;
	}

	public static void main(String[] arguments) {
		Options options = null;
		try {
			options = createOptions();
		} catch (Exception exp) {
			System.err.println("Internal error initializing the program options: " + exp.getMessage());
			exp.printStackTrace();
			System.exit(-1);
		}
		CommandLine line = null;
		try {
			// create the parser
			CommandLineParser parser = new DefaultParser();
			// parse the command line arguments:
			line = parser.parse(options, arguments);
		} catch (Exception exp) {
			System.err.println("Illegal or malformed option(s): " + exp.getMessage());
			usage(options, -2);
		}

		try {
			Download_NZZ downloader = new Download_NZZ();
			downloader.processCommandLine(line, options);
			downloader.setUpBrowser();
			downloader.getRidOfCookieGarbage();
			downloader.login();
			downloader.downloadEPaper();
			downloader.closeBrowser();
		} catch (Throwable t) {
			System.err.println("error executing " + Download_NZZ.class.getSimpleName());
			t.printStackTrace();
		}
	}
}