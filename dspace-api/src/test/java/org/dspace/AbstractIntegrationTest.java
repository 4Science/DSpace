/**
 * The contents of this file are subject to the license and copyright
 * detailed in the LICENSE and NOTICE files at the root of the source
 * tree and available online at
 *
 * http://www.dspace.org/license/
 */
package org.dspace;

import java.io.BufferedWriter;
import java.io.FileWriter;
import java.io.IOException;
import java.io.Writer;
import java.lang.reflect.Field;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.FileTime;

import org.dspace.discovery.MockSolrSearchCore;
import org.dspace.services.factory.DSpaceServicesFactory;
import org.apache.commons.configuration2.reloading.CombinedReloadingController;
import org.apache.commons.configuration2.reloading.FileHandlerReloadingDetector;
import org.apache.commons.configuration2.reloading.ReloadingController;
import org.apache.commons.configuration2.reloading.ReloadingControllerSupport;
import org.apache.commons.configuration2.reloading.ReloadingDetector;
import org.dspace.servicemanager.config.DSpaceConfigurationService;
import org.dspace.utils.DSpace;
import org.junit.After;
import org.junit.Before;
import org.junit.Ignore;

/**
 * This is the base class for Integration Tests. It inherits from the class
 * AbstractUnitTest the structure (database, file system) required by DSpace to
 * run tests.
 *
 * It also contains some generic mocks and utilities that are needed by the
 * integration tests developed for DSpace
 *
 * @author pvillega
 */
@Ignore
public class AbstractIntegrationTest extends AbstractUnitTest {

    /**
     * holds the size of the local.cfg file, see {@link #cleanExtraConfigurations()}
     **/
    private long initialLocalCfgSize;

    /**
     * set to true if the local cfg has been manipulated
     */
    private boolean localCfgChanged = false;

    @Override
    @Before
    /**
     * Extend the {@link AbstractUnitTest#init} method to deal with extra
     * configuration that can be manipulated at runtime during the Integration Test
     */
    public void init() {
        super.init();
        String extraConfPath = getLocalConfigurationFilePath();
        FileChannel fileOpen;
        try {
            fileOpen = FileChannel.open(Paths.get(extraConfPath), StandardOpenOption.READ);
            initialLocalCfgSize = fileOpen.size();
            fileOpen.close();
        } catch (IOException e) {
            throw new RuntimeException(e.getMessage(), e);
        }
    }

    @Override
    @After
    /**
     * Extend the {@link AbstractUnitTest#destroy} method to deal with extra
     * configurations that can be manipulated at runtime during the Integration Test
     */
    public void destroy() {
        super.destroy();
        cleanExtraConfigurations();
        // Clear the search core.
        MockSolrSearchCore searchService = DSpaceServicesFactory.getInstance().getServiceManager()
                                            .getServiceByName(null, MockSolrSearchCore.class);
        searchService.reset();
    }

    /**
     * Restore the local.cfg file to its initial size
     */
    protected void cleanExtraConfigurations() {
        if (!localCfgChanged) {
            // return immediately as no changes have been applied so we can avoid to wait
            // for configuration reload
            return;
        }
        String extraConfPath = getLocalConfigurationFilePath();
        try {
            FileChannel.open(Paths.get(extraConfPath), StandardOpenOption.WRITE)
                .truncate(initialLocalCfgSize).close();
            touchConfigurationFile(Paths.get(extraConfPath));
            localCfgChanged = false;
            // reload synchronously instead of waiting for the filesystem watcher refresh delay
            reloadConfigurationNow();
        } catch (IOException e) {
            throw new RuntimeException(e.getMessage(), e);
        }
    }

    /**
     * 
     * @return the full path to the in use local.cfg file
     */
    private String getLocalConfigurationFilePath() {
        return new DSpace().getConfigurationService()
                .getProperty("dspace.dir") + "/config/local.cfg";
    }

    /**
     * Append the input text to the current local.cfg file assuring
     * that the new text goes in a new line and reload the configuration synchronously
     * 
     * @param textToAppend
     */
    protected void appendToLocalConfiguration(String textToAppend) {
        String extraConfPath = getLocalConfigurationFilePath();
        try (Writer output = new BufferedWriter(
                new FileWriter(extraConfPath, StandardCharsets.UTF_8, true))) {
            output.append("\n");
            output.append(textToAppend);
            output.flush();
            output.close();
            touchConfigurationFile(Paths.get(extraConfPath));
            localCfgChanged = true;
            // reload synchronously instead of waiting for the filesystem watcher refresh delay
            reloadConfigurationNow();
        } catch (IOException e) {
            throw new RuntimeException(e.getMessage(), e);
        }
    }

    /**
     * Ensure the configuration file modification time changes even when two updates happen within the same
     * millisecond, so the Commons Configuration reloading detector notices the change.
     */
    private void touchConfigurationFile(Path path) throws IOException {
        long previous = Files.getLastModifiedTime(path).toMillis();
        // Advance by more than a second so the change is visible even on filesystems
        // whose mtime resolution is one second.
        long timestamp = Math.max(System.currentTimeMillis(), previous + 2000L);
        Files.setLastModifiedTime(path, FileTime.fromMillis(timestamp));
    }

    /**
     * Force a synchronous configuration reload, bypassing the 5 second refresh delay of Commons Configuration's
     * file reloading detector (which exists to avoid checking the filesystem too frequently).
     */
    private void reloadConfigurationNow() {
        DSpaceConfigurationService configurationService =
                (DSpaceConfigurationService) new DSpace().getConfigurationService();
        try {
            Field builderField = DSpaceConfigurationService.class.getDeclaredField("configurationBuilder");
            builderField.setAccessible(true);
            Object builder = builderField.get(configurationService);
            if (builder instanceof ReloadingControllerSupport) {
                resetReloadingDelays(((ReloadingControllerSupport) builder).getReloadingController());
            }
        } catch (ReflectiveOperationException e) {
            throw new RuntimeException("Unable to force configuration reload", e);
        }
        // Accessing the configuration triggers the Commons Configuration reloading listener. Once the refresh
        // delay is bypassed, the modified local.cfg is detected and the CombinedConfiguration is rebuilt.
        configurationService.getConfiguration();
    }

    private void resetReloadingDelays(ReloadingController controller) {
        if (controller instanceof CombinedReloadingController) {
            for (ReloadingController subController
                    : ((CombinedReloadingController) controller).getSubControllers()) {
                resetReloadingDelays(subController);
            }
        }
        resetReloadingDetectorDelay(controller.getDetector());
    }

    /**
     * Reset the refresh delay of the underlying {@link FileHandlerReloadingDetector}. The file based reloading
     * controller wraps the actual detector in an anonymous delegate, so unwrap it before clearing the delay.
     */
    private void resetReloadingDetectorDelay(ReloadingDetector detector) {
        try {
            if (detector instanceof FileHandlerReloadingDetector) {
                Field lastCheckedField = FileHandlerReloadingDetector.class
                        .getDeclaredField("lastCheckedMillis");
                lastCheckedField.setAccessible(true);
                lastCheckedField.setLong(detector, 0L);
                // Force the next check to report a change even if this detector has not recorded a
                // baseline modification time yet. A zero value would only initialize the baseline.
                Field lastModifiedField = FileHandlerReloadingDetector.class
                        .getDeclaredField("lastModifiedMillis");
                lastModifiedField.setAccessible(true);
                lastModifiedField.setLong(detector, 1L);
                return;
            }
            for (Field field : detector.getClass().getDeclaredFields()) {
                field.setAccessible(true);
                Object value = field.get(detector);
                if (value instanceof ReloadingDetector) {
                    resetReloadingDetectorDelay((ReloadingDetector) value);
                } else if (value != null) {
                    try {
                        Field resultDetectorField = value.getClass()
                                .getDeclaredField("resultReloadingDetector");
                        resultDetectorField.setAccessible(true);
                        Object resultDetector = resultDetectorField.get(value);
                        if (resultDetector instanceof ReloadingDetector) {
                            resetReloadingDetectorDelay((ReloadingDetector) resultDetector);
                        }
                    } catch (NoSuchFieldException ignored) {
                        // not a wrapped file based reloading detector
                    }
                }
            }
        } catch (ReflectiveOperationException e) {
            throw new RuntimeException("Unable to reset configuration reload delay", e);
        }
    }
}
