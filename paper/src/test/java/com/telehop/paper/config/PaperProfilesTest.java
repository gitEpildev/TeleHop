package com.telehop.paper.config;

import com.telehop.common.config.ConfigYaml;
import com.telehop.common.config.DeploymentConfig;
import org.bukkit.plugin.java.JavaPlugin;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.nio.file.Files;
import java.nio.file.Path;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

class PaperProfilesTest {
    @TempDir Path dir;

    private JavaPlugin plugin() {
        var plugin = mock(JavaPlugin.class);
        when(plugin.getDataFolder()).thenReturn(dir.toFile());
        when(plugin.getResource(anyString())).thenAnswer(call -> getClass().getClassLoader().getResourceAsStream(call.getArgument(0)));
        return plugin;
    }

    @Test void freshInstallationHasThreeProfilesAndOnlySharedFilesInTheConfigRoot() throws Exception {
        var selected = PaperProfiles.prepareFiles(dir, plugin(), true);
        assertEquals(DeploymentConfig.Mode.SINGLE, selected.mode());
        assertFalse(ConfigMigrator.needsMigration(plugin()));
        var selector = Files.readString(dir.resolve("config.yml"));
        ConfigMigrator.migrate(plugin());
        assertEquals(selector, Files.readString(dir.resolve("config.yml")));
        assertFalse(Files.exists(dir.resolve("config.yml.old")));
        var identity = ConfigYaml.read(selected.profileDirectory(dir).resolve("general.yml"));
        assertNotEquals("lobby", identity.get("server-name"));
        assertEquals(identity.get("server-name"), identity.get("hub-server"));
        assertEquals(java.util.Map.of(), identity.get("servers"));
        assertEquals(java.util.Map.of(), identity.get("regions"));
        assertTrue(ConfigYaml.flag(identity, "messaging.network-enabled", false));
        try (var entries = Files.list(dir.resolve("config"))) {
            assertEquals(java.util.Set.of("single", "multi", "custom", "database.yml", "WIKI.md"),
                    entries.map(p -> p.getFileName().toString()).collect(java.util.stream.Collectors.toSet()));
        }
        for (String profile : java.util.List.of("single", "multi", "custom")) {
            var respawn = ConfigYaml.read(dir.resolve("config").resolve(profile).resolve("respawn.yml"));
            assertEquals("", ConfigYaml.get(respawn, "random-respawn.world", null));
            assertEquals(java.util.List.of(), ConfigYaml.get(respawn, "random-respawn.excluded-worlds", null));
            try (var files = Files.list(dir.resolve("config").resolve(profile))) {
                var expected = new java.util.HashSet<>(java.util.Set.of("general.yml", "features.yml", "spawns.yml",
                        "teleport.yml", "tpa.yml", "rtp.yml", "respawn.yml", "home.yml"));
                if (!profile.equals("single")) expected.addAll(java.util.Set.of("messaging.yml", "regions.yml"));
                assertEquals(expected,
                        files.map(p -> p.getFileName().toString()).collect(java.util.stream.Collectors.toSet()));
            }
        }
    }

    @EnumSource(DeploymentConfig.Mode.class)
    @ParameterizedTest void networkLocationUpgradePreservesTheActiveAndInactivePlayerMenus(DeploymentConfig.Mode mode) throws Exception {
        Files.writeString(dir.resolve("config.yml"), DeploymentConfig.initial(mode, false));
        var selected = PaperProfiles.prepareFiles(dir, plugin(), true);
        Path rtp = selected.profileDirectory(dir).resolve("rtp.yml");
        assertEquals("auto", PaperProfiles.yaml(rtp).get(PaperProfiles.USE_NETWORK_LOCATIONS));
        Path other = dir.resolve("config").resolve(mode == DeploymentConfig.Mode.MULTI ? "single" : "multi").resolve("rtp.yml");
        byte[] inactive = Files.readAllBytes(other);
        var older = PaperProfiles.yaml(rtp);
        older.set(PaperProfiles.USE_NETWORK_LOCATIONS, null);
        older.set("rtp.gui.region-menu.title", "Our destinations");
        older.save(rtp.toFile());
        PaperProfiles.prepareFiles(dir, plugin(), false);
        var upgraded = PaperProfiles.yaml(rtp);
        assertEquals(Boolean.FALSE, upgraded.get(PaperProfiles.USE_NETWORK_LOCATIONS));
        assertEquals("Our destinations", upgraded.getString("rtp.gui.region-menu.title"));
        assertArrayEquals(inactive, Files.readAllBytes(other));
        upgraded.set(PaperProfiles.USE_NETWORK_LOCATIONS, true);
        upgraded.save(rtp.toFile());
        byte[] optedIn = Files.readAllBytes(rtp);
        PaperProfiles.prepareFiles(dir, plugin(), false);
        assertArrayEquals(optedIn, Files.readAllBytes(rtp));
    }

    @Test void upgradesDimensionStylesWithoutChangingTheOperatorsMenu() throws Exception {
        Path profile = PaperProfiles.prepareFiles(dir, plugin(), true).profileDirectory(dir);
        Path file = profile.resolve("rtp.yml");
        Files.writeString(file, """
                rtp:
                  dimensions: {overworld: harbour, caves: deep_mines}
                  gui:
                    region-menu: {spaced-up-to: 3}
                    dimension-defaults:
                      overworld: {material: MOSS_BLOCK}
                    dimension-items:
                      overworld: {name: Harbour, lore: [Welcome]}
                      caves: {material: STONE, name: Caverns}
                """);
        PaperProfiles.prepareFiles(dir, plugin(), false);
        var active = PaperProfiles.yaml(file);
        assertEquals(3, active.getInt(PaperProfiles.REGION_SPACING));
        assertEquals("MOSS_BLOCK", active.getString("rtp.gui.dimension-defaults.overworld.material"));
        assertTrue(active.getString("rtp.gui.dimension-defaults.overworld.name").contains("<gradient:"));
        assertEquals("END_STONE", active.getString("rtp.gui.dimension-defaults.end.material"));
        assertEquals("Harbour", active.getString("rtp.gui.dimension-items.overworld.name"));
        assertEquals(java.util.List.of("Welcome"), active.getStringList("rtp.gui.dimension-items.overworld.lore"));
        assertEquals("Caverns", active.getString("rtp.gui.dimension-items.caves.name"));
        assertEquals("deep_mines", active.getString("rtp.dimensions.caves"));
        assertFalse(active.contains("rtp.dimensions.end"));
        String saved = Files.readString(file);
        PaperProfiles.prepareFiles(dir, plugin(), false);
        assertEquals(saved, Files.readString(file));
    }

    @Test void upgradeAddsTheHubRespawnSwitchAndKeepsTheOperatorsChoiceOnRestart() throws Exception {
        var plugin = plugin();
        var settings = mock(PaperSettings.class);
        when(settings.language()).thenReturn("en");
        when(plugin.getServer()).thenReturn(mock(org.bukkit.Server.class));
        when(plugin.getLogger()).thenReturn(java.util.logging.Logger.getAnonymousLogger());
        try (var loader = mockStatic(PaperSettings.class)) {
            loader.when(() -> PaperSettings.load(any(Path.class), any(DeploymentConfig.class))).thenReturn(settings);
            Path features = PaperProfiles.initialise(plugin).profileDirectory(dir).resolve("features.yml");
            var old = PaperProfiles.yaml(features);
            old.set("features.hub-respawn", null);
            old.set("features.spawn", false);
            old.set("features.hub-spawn", null);
            old.set("features.void-rescue", null);
            Path respawn = features.resolveSibling("respawn.yml");
            var previous = PaperProfiles.yaml(respawn);
            previous.set("void-rescue", null);
            previous.set("random-respawn.radius", 1750);
            previous.set("random-respawn.respect-bed-spawn", false);
            previous.set("random-respawn.excluded-worlds", java.util.List.of("arena_*"));
            previous.setComments("random-respawn.radius", java.util.List.of("Use our existing arena radius."));
            previous.save(respawn.toFile());
            old.save(features.toFile());

            PaperProfiles.initialise(plugin);
            var upgraded = PaperProfiles.yaml(features);
            assertEquals(Boolean.TRUE, upgraded.get("features.hub-respawn"));
            assertEquals(Boolean.FALSE, upgraded.get("features.spawn"));
            assertEquals(Boolean.FALSE, upgraded.get("features.hub-spawn"));
            assertEquals(Boolean.FALSE, upgraded.get("features.void-rescue"));
            var respawnAfter = PaperProfiles.yaml(respawn);
            assertEquals(java.util.List.of(), respawnAfter.get("void-rescue.worlds"));
            assertEquals(Boolean.TRUE, respawnAfter.get("void-rescue.include-spectators"));
            assertEquals(1750, respawnAfter.getInt("random-respawn.radius"));
            assertFalse(respawnAfter.getBoolean("random-respawn.respect-bed-spawn"));
            assertEquals(java.util.List.of("arena_*"), respawnAfter.getStringList("random-respawn.excluded-worlds"));
            assertEquals(java.util.List.of("Use our existing arena radius."), respawnAfter.getComments("random-respawn.radius"));
            assertTrue(Files.readString(respawn).contains("TeleHop - Random Respawn Configuration"));
            upgraded.set("features.hub-spawn", true);
            upgraded.set("features.hub-respawn", false);
            upgraded.save(features.toFile());
            respawnAfter.set("void-rescue.include-spectators", false);
            respawnAfter.set("void-rescue.worlds", java.util.List.of("custom:hub"));
            respawnAfter.save(respawn.toFile());
            PaperProfiles.initialise(plugin);
            assertEquals(Boolean.FALSE, PaperProfiles.yaml(respawn).get("void-rescue.include-spectators"));
            assertEquals(java.util.List.of("custom:hub"), PaperProfiles.yaml(respawn).getStringList("void-rescue.worlds"));
            assertEquals(Boolean.FALSE, PaperProfiles.yaml(features).get("features.hub-respawn"));
            assertEquals(Boolean.TRUE, PaperProfiles.yaml(features).get("features.hub-spawn"));
        }
    }

    @Test void startupRepairsMissingCommandsOnlyWhenAutomaticMigrationIsEnabled() throws Exception {
        var plugin = plugin();
        var settings = mock(PaperSettings.class);
        when(settings.language()).thenReturn("en");
        when(plugin.getServer()).thenReturn(mock(org.bukkit.Server.class));
        when(plugin.getLogger()).thenReturn(java.util.logging.Logger.getAnonymousLogger());
        try (var loader = mockStatic(PaperSettings.class)) {
            loader.when(() -> PaperSettings.load(any(Path.class), any(DeploymentConfig.class))).thenReturn(settings);
            PaperProfiles.initialise(plugin);
            Path selector = dir.resolve("config.yml");
            String enabled = Files.readString(selector);
            Files.writeString(selector, enabled.replace("automatic: true", "automatic: false"));
            Path missing = dir.resolve("commands/hub.yml");
            Files.delete(missing);
            Path existing = dir.resolve("commands/back.yml");
            String edited = "# site settings\nback: {}\n";
            Files.writeString(existing, edited);
            // A retained 3.x file must never resurrect an old command after migration.
            Files.writeString(dir.resolve("config/commands.yml"), "hub: [obsolete]\n");
            Path history = dir.resolve("migrations/history.log");
            var original = Files.readAllLines(history);

            var error = assertThrows(IllegalStateException.class, () -> PaperProfiles.initialise(plugin));
            assertTrue(error.getMessage().contains("migration.automatic"), error::getMessage);
            assertFalse(Files.exists(missing));
            assertEquals(original, Files.readAllLines(history));
            Files.writeString(selector, enabled);
            PaperProfiles.initialise(plugin);
            assertEquals(PaperProfiles.resource(plugin, "commands/hub.yml"), Files.readString(missing));
            assertEquals(edited, Files.readString(existing));
            var repaired = Files.readAllLines(history);
            assertEquals(original.size() + 1, repaired.size());
            PaperProfiles.initialise(plugin);
            assertEquals(repaired, Files.readAllLines(history));
        }
    }

    @ParameterizedTest
    @EnumSource(DeploymentConfig.Mode.class)
    void everyInstalledProfileUsesItsPackagedTemplates(DeploymentConfig.Mode active) throws Exception {
        var plugin = plugin();
        Files.writeString(dir.resolve("config.yml"), "mode: " + active + "\n");
        PaperProfiles.prepareFiles(dir, plugin, true);
        for (var mode : DeploymentConfig.Mode.values()) {
            Path profile = dir.resolve("config").resolve(mode.name().toLowerCase(java.util.Locale.ROOT));
            try (var installed = Files.list(profile)) {
                for (var file : installed.toList()) {
                    String name = file.getFileName().toString();
                    String contents = PaperProfiles.resource(plugin, PaperProfiles.template(mode, name));
                    if (!name.equals("general.yml")) {
                        assertEquals(contents, Files.readString(file), file.toString());
                        continue;
                    }
                    var expected = ConfigYaml.parse(contents, name);
                    var generated = ConfigYaml.read(file);
                    var backend = generated.get("server-name");
                    assertNotEquals("", backend);
                    expected.put("server-name", backend);
                    expected.put("hub-server", backend);
                    assertEquals(expected, generated, file.toString());
                    assertEquals(mode == DeploymentConfig.Mode.MULTI, ConfigYaml.flag(generated, "multi-proxy.enabled", false));
                }
            }
        }
    }

    @Test void existingFlatStandaloneMessagingOverridesTheBundledInlineDefaults() throws Exception {
        var old = Files.createDirectories(dir.resolve("config"));
        Files.writeString(old.resolve("messaging.yml"), "messaging: {network-enabled: false, request-timeout-ms: 18300}\n");
        var profile = PaperProfiles.prepareFiles(dir, plugin(), true).profileDirectory(dir);
        var general = ConfigYaml.read(profile.resolve("general.yml"));
        assertFalse(ConfigYaml.flag(general, "messaging.network-enabled", true));
        assertEquals(18300, ConfigYaml.get(general, "messaging.request-timeout-ms", null));
        assertFalse(Files.exists(profile.resolve("messaging.yml")));
    }

    @Test void explicitReplacementWinsWhileObsoleteHubFlagIsRemoved() throws Exception {
        Path old = Files.createDirectories(dir.resolve("config"));
        Files.writeString(old.resolve("features.yml"), "features: {hub: false, rtp: false}\nextra: retained\n");
        String spawns = "# keep routes\nhub-command: {enabled: true}\ndestinations: {}\n";
        Files.writeString(old.resolve("spawns.yml"), spawns);
        Files.writeString(old.resolve("general.yml"), "server-name: station\nmulti-proxy: {enabled: true}\ncustom: preserved\n"
                + "regions: {one: {hub: station, servers: [station]}}\nmessaging: {request-timeout-ms: 3400}\n");
        var selected = PaperProfiles.prepareFiles(dir, plugin(), true);
        assertEquals(DeploymentConfig.Mode.MULTI, selected.mode());
        var profile = selected.profileDirectory(dir);
        assertFalse(ConfigYaml.flag(ConfigYaml.read(profile.resolve("features.yml")), "features.hub", true));
        assertFalse(ConfigYaml.flag(ConfigYaml.read(profile.resolve("features.yml")), "features.rtp", true));
        assertFalse(ConfigYaml.read(profile.resolve("spawns.yml")).containsKey("hub-command"));
        assertEquals("preserved", ConfigYaml.read(profile.resolve("general.yml")).get("custom"));
        assertEquals(3400, ConfigYaml.get(ConfigYaml.read(profile.resolve("messaging.yml")), "messaging.request-timeout-ms", null));
        assertEquals("station", ConfigYaml.get(ConfigYaml.read(profile.resolve("regions.yml")), "regions.one.hub", null));
        assertEquals(spawns, Files.readString(old.resolve("spawns.yml")));
        assertTrue(Files.isRegularFile(dir.resolve("config/single/spawns.yml")));
    }

    @Test void incompleteSelectorMustNotBeTreatedAsAnOldMonolithicFile() throws Exception {
        var selector = dir.resolve("config.yml");
        Files.writeString(selector, "config-version: 1\n");
        assertThrows(IllegalArgumentException.class, () -> PaperProfiles.prepareFiles(dir, plugin(), true));
        assertEquals("config-version: 1\n", Files.readString(selector));
        assertFalse(Files.exists(dir.resolve("config.yml.old")));
    }

    @Test void missingLegacySelectorsKeepTheirWorldsAndMenuMaterials() throws Exception {
        var old = Files.createDirectories(dir.resolve("config"));
        Files.writeString(old.resolve("respawn.yml"), "random-respawn: {excluded-worlds: [private_gardens]}\n");
        Files.writeString(old.resolve("rtp.yml"), "rtp: {max-radius: 1200}\n");
        var profile = PaperProfiles.prepareFiles(dir, plugin(), true).profileDirectory(dir);
        var yaml = ConfigYaml.read(profile.resolve("rtp.yml"));
        var respawn = ConfigYaml.read(profile.resolve("respawn.yml"));
        assertEquals("world", ConfigYaml.get(respawn, "random-respawn.world", null));
        assertEquals(java.util.List.of("private_gardens"), ConfigYaml.get(respawn, "random-respawn.excluded-worlds", null));
        assertEquals("world_nether", ConfigYaml.get(yaml, "rtp.dimensions.nether", null));
        assertEquals("overworld", ConfigYaml.get(yaml, "rtp.default-dimension", null));
        assertEquals("END_STONE", ConfigYaml.get(yaml, "rtp.gui.dimension-defaults.end.material", null));
        assertNull(ConfigYaml.get(yaml, "rtp.gui.dimension-items.end.material", null));
        assertEquals(1200, ConfigYaml.get(yaml, "rtp.max-radius", null));
    }

    @Test void inheritsHubSettingWhenReplacementIsAbsentAndMigratesCustomAliases() throws Exception {
        Path old = Files.createDirectories(dir.resolve("config"));
        Files.writeString(old.resolve("spawns.yml"), "hub-command: {enabled: true}\nrouting: {enabled: false}\n");
        Files.writeString(old.resolve("commands.yml"), "spawn: [station, base]\n");
        var result = PaperProfiles.prepareFiles(dir, plugin(), true);
        assertTrue(result.customNames());
        assertTrue(ConfigYaml.flag(ConfigYaml.read(result.profileDirectory(dir).resolve("features.yml")), "features.hub", false));
        assertFalse(Files.readString(result.profileDirectory(dir).resolve("spawns.yml")).contains("hub-command"));
    }

    @Test void languageBackfillKeepsCustomTextAndRejectsLostSubstitutions() throws Exception {
        var plugin = plugin();
        Path messages = Files.createDirectories(dir.resolve("languages")).resolve("en.yml");
        Files.writeString(messages, "# Team wording\nprefix: 'Example '\n");
        LanguageFiles.complete(plugin, dir);
        assertEquals("Example ", LanguageFiles.load(dir, "en", plugin).getString("prefix"));
        assertFalse(LanguageFiles.incomplete(plugin, dir));
        // A bundled language file is a more realistic fixture than a hard-coded example key.
        String packaged = PaperProfiles.resource(plugin, "languages/en.yml");
        String found = packaged.lines().filter(line -> !line.startsWith("#") && line.contains(":") && line.contains("<target>")).findFirst().orElseThrow();
        String key = found.substring(0, found.indexOf(':'));
        Files.writeString(messages, key + ": 'missing the target'\n");
        assertThrows(IllegalArgumentException.class, () -> LanguageFiles.load(dir, "en", plugin));
    }
}
