package deltazero.amarok;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.After;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import deltazero.amarok.ui.ZipViewerActivity;
import deltazero.amarok.utils.ZipPreviewRegistry;

@RunWith(RobolectricTestRunner.class)
public class ZipArchiveNavigationTest {

    @Rule
    public TemporaryFolder tempFolder = new TemporaryFolder();

    @After
    public void tearDown() {
        ZipPreviewRegistry.clear();
    }

    @Test
    public void buildCategoryPlaylist_filtersMatchingCategoryAndTracksStartIndex() throws Exception {
        File previewDir = tempFolder.newFolder("zip_preview");
        File archive = tempFolder.newFile("bundle.zip");

        List<ZipViewerActivity.ZipItem> entries = Arrays.asList(
                new ZipViewerActivity.ZipItem("folder/", 0, 0, true),
                new ZipViewerActivity.ZipItem("folder/first.jpg", 10, 8, false),
                new ZipViewerActivity.ZipItem("folder/clip.mp4", 20, 15, false),
                new ZipViewerActivity.ZipItem("notes.txt", 5, 5, false),
                new ZipViewerActivity.ZipItem("second.png", 12, 10, false),
                new ZipViewerActivity.ZipItem("third.webp", 14, 11, false)
        );

        ArrayList<String> outPaths = new ArrayList<>();
        ArrayList<String> outTitles = new ArrayList<>();
        int startIndex = ZipViewerActivity.buildCategoryPlaylist(
                archive,
                previewDir,
                entries,
                entries.get(4), // second.png
                ZipViewerActivity.MediaCategory.IMAGE,
                outPaths,
                outTitles
        );

        assertEquals(1, startIndex);
        assertEquals(Arrays.asList("first.jpg", "second.png", "third.webp"), outTitles);
        assertEquals(3, outPaths.size());
        for (String path : outPaths) {
            assertTrue(ZipPreviewRegistry.isRegistered(new File(path)));
        }
    }

    @Test
    public void buildCategoryPlaylist_skipsZipSlipEntries() throws Exception {
        File previewDir = tempFolder.newFolder("zip_preview");
        File archive = tempFolder.newFile("mixed.zip");

        List<ZipViewerActivity.ZipItem> entries = Arrays.asList(
                new ZipViewerActivity.ZipItem("../escape.mp4", 10, 8, false),
                new ZipViewerActivity.ZipItem("safe_a.mp4", 10, 8, false),
                new ZipViewerActivity.ZipItem("safe_b.mp4", 10, 8, false)
        );

        ArrayList<String> outPaths = new ArrayList<>();
        ArrayList<String> outTitles = new ArrayList<>();
        int startIndex = ZipViewerActivity.buildCategoryPlaylist(
                archive,
                previewDir,
                entries,
                entries.get(2),
                ZipViewerActivity.MediaCategory.VIDEO,
                outPaths,
                outTitles
        );

        assertEquals(1, startIndex);
        assertEquals(Arrays.asList("safe_a.mp4", "safe_b.mp4"), outTitles);
    }

    @Test
    public void ensureExtracted_lazilyExtractsRegisteredSiblingEntry() throws Exception {
        File previewDir = tempFolder.newFolder("zip_preview");
        File archive = tempFolder.newFile("notes.zip");

        try (ZipOutputStream zos = new ZipOutputStream(new FileOutputStream(archive))) {
            zos.putNextEntry(new ZipEntry("dir/one.txt"));
            zos.write("first note".getBytes(StandardCharsets.UTF_8));
            zos.closeEntry();

            zos.putNextEntry(new ZipEntry("dir/two.txt"));
            zos.write("second note".getBytes(StandardCharsets.UTF_8));
            zos.closeEntry();
        }

        File secondDest = ZipPreviewRegistry.resolveSafeDestination(previewDir, "dir/two.txt");
        ZipPreviewRegistry.register(secondDest, archive, previewDir, "dir/two.txt");
        assertFalse(secondDest.exists());

        assertTrue(ZipPreviewRegistry.ensureExtracted(secondDest));
        assertTrue(secondDest.exists());
        assertEquals("second note", Files.readString(secondDest.toPath(), StandardCharsets.UTF_8));
    }

    @Test(expected = SecurityException.class)
    public void resolveSafeDestination_blocksTraversalOutsidePreviewRoot() throws Exception {
        File previewDir = tempFolder.newFolder("zip_preview");
        ZipPreviewRegistry.resolveSafeDestination(previewDir, "../../outside.txt");
    }
}
