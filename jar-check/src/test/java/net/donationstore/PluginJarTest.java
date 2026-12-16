package net.donationstore;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.Parameterized;
import org.junit.runners.Parameterized.Parameter;
import org.junit.runners.Parameterized.Parameters;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.jar.JarFile;
import java.util.zip.ZipEntry;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

@RunWith(Parameterized.class)
public class PluginJarTest {

    private static final String VERSION = System.getProperty("plugin.version");
    private static final String BUNDLED = "net/donationstore/plugin/internal/";
    private static final Set<String> LIBRARIES = Set.of("jackson", "kotlin", "lang3", "okhttp3", "okio");
    private static final Set<String> ALLOWED_LICENSES = Set.of("Apache-2.0");

    @Parameters(name = "{0}")
    public static Object[][] plugins() {
        return new Object[][]{
                {"bukkit", "plugin.yml"},
                {"bungeecord", "plugin.yml"},
                {"sponge", "META-INF/sponge_plugins.json"},
                {"velocity", "velocity-plugin.json"},
        };
    }

    @Parameter(0)
    public String module;
    @Parameter(1)
    public String descriptor;

    private Path target;
    private JarFile jar;
    private List<String> names;

    @Before
    public void openJar() throws IOException {
        target = Path.of("..", module, "target");
        jar = new JarFile(target.resolve("donation-store-" + module + "-" + VERSION + ".jar").toFile());
        names = jar.stream().map(ZipEntry::getName).toList();
    }

    @After
    public void closeJar() throws IOException {
        jar.close();
    }

    @Test
    public void everyFileIsThereOnce() {
        assertEquals(new TreeSet<>(names).size(), names.size());
    }

    @Test
    public void everyClassIsOursOrRelocated() {
        assertEquals(List.of(), names.stream()
                .filter(name -> name.endsWith(".class") && !name.startsWith("net/donationstore/"))
                .toList());
    }

    @Test
    public void onlyTheExpectedLibrariesAreBundled() {
        Set<String> bundled = new HashSet<>();
        for (String name : names) {
            if (name.startsWith(BUNDLED) && name.endsWith(".class")) {
                bundled.add(name.substring(BUNDLED.length()).split("/")[0]);
            }
        }
        assertEquals(LIBRARIES, bundled);
    }

    @Test
    public void serviceFilesNameRelocatedClasses() throws IOException {
        List<String> services = names.stream()
                .filter(name -> name.startsWith("META-INF/services/") && !name.endsWith("/"))
                .toList();
        assertTrue(!services.isEmpty());
        for (String service : services) {
            assertClassExists(service.substring("META-INF/services/".length()));
            for (String provider : read(service).split("\\s+")) {
                assertClassExists(provider);
            }
        }
    }

    @Test
    public void descriptorHasTheReleaseVersionAndMainClass() throws IOException {
        String text = read(descriptor);
        // The descriptors are YAML and JSON, with and without quotes
        assertTrue(text, text.replaceAll("[\"' ]", "").contains("version:" + VERSION));

        String main = "net.donationstore." + module + ".DonationStorePlugin";
        assertTrue(text, text.contains(main));
        assertClassExists(main);
    }

    @Test
    public void everyBundledLibraryHasAnAllowedLicense() throws IOException {
        JsonNode components = new ObjectMapper().readTree(target.resolve("bom.json").toFile()).path("components");
        assertTrue(!components.isEmpty());
        for (JsonNode component : components) {
            if (component.path("group").asText().equals("net.donationstore")) {
                continue;
            }
            JsonNode licenses = component.path("licenses");
            assertTrue(component.path("purl").asText() + " has no license", !licenses.isEmpty());
            for (JsonNode license : licenses) {
                String id = license.path("license").path("id").asText();
                assertTrue(component.path("purl").asText() + " has license " + license, ALLOWED_LICENSES.contains(id));
            }
        }
    }

    private void assertClassExists(String name) {
        assertNotNull(name + " is not in the jar", jar.getEntry(name.replace('.', '/') + ".class"));
    }

    private String read(String name) throws IOException {
        ZipEntry entry = jar.getEntry(name);
        assertNotNull(name + " is not in the jar", entry);
        try (InputStream stream = jar.getInputStream(entry)) {
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
