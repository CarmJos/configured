package cc.carm.lib.configuration.tests;

import cc.carm.lib.configuration.multi.MultiFileConfiguration;
import cc.carm.lib.configuration.source.ConfigurationHolder;
import cc.carm.lib.configuration.source.section.ConfigureSection;
import cc.carm.lib.configuration.source.yaml.YAMLConfigFactory;
import org.jetbrains.annotations.NotNull;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;
import java.util.UUID;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class MultiFileTests {

    @Rule
    public final TemporaryFolder temp = new TemporaryFolder();

    @Test
    public void removalRespectsCustomFilenameAndSuffixAcrossReloads() throws IOException {
        UUID key = UUID.randomUUID();
        UserProfile profile = new UserProfile(key, "John Doe", "john@example.com", "123123123");
        File folder = temp.getRoot();
        File target = new File(folder, "profile-" + key + ".yaml");
        File keyYaml = temp.newFile(key + ".yml");
        File prefixedYaml = temp.newFile("profile-" + key + ".yml");

        new PrefixedProfileStorage(folder).update(key, profile);
        assertTrue(target.isFile());

        ProfileStorage storage = new PrefixedProfileStorage(folder);
        assertEquals(profile, storage.get(key));
        assertEquals(profile, storage.update(key, null));
        assertFalse(target.exists());
        assertTrue(keyYaml.isFile());
        assertTrue(prefixedYaml.isFile());
        assertNull(new PrefixedProfileStorage(folder).get(key));
    }

    @Test
    public void test() {

        ProfileStorage storage = new ProfileStorage(new File(new File("target"), "test-profiles"));

        // Add (or create) a new entry to file.
        UserProfile profile = new UserProfile(UUID.randomUUID(), "John Doe", "john@google.com", "123123123");
        storage.update(profile.getUniqueId(), profile);

        // Read files.
        System.out.println("Current users: ");
        storage.values().forEach((k, v) -> {
            System.out.println("# " + k);
            System.out.println("- " + v.getName() + " (" + v.getEmail() + ", " + v.getPhone() + ")");
        });

    }

    private static class PrefixedProfileStorage extends ProfileStorage {

        PrefixedProfileStorage(File dataFolder) {
            super(dataFolder, ".yaml");
        }

        @Override
        public String keyToFilename(@NotNull UUID key) {
            return "profile-" + key;
        }

        @Override
        public UUID extractKeyFromFilename(@NotNull String fileName) {
            return UUID.fromString(fileName.substring("profile-".length()));
        }
    }

    public static class ProfileStorage extends MultiFileConfiguration<UUID, UserProfile> {

        public ProfileStorage(@NotNull File dataFolder) {
            this(dataFolder, ".yml");
        }

        ProfileStorage(@NotNull File dataFolder, @NotNull String extensionSuffix) {
            super(dataFolder, extensionSuffix);
        }

        @Override
        public UserProfile read(@NotNull UUID key, @NotNull ConfigurationHolder<?> holder) {
            ConfigureSection conf = holder.config();
            return new UserProfile(
                key,
                conf.getString("name", "Unknown"),
                conf.getString("email", "unset"),
                conf.getString("phone", "123123123")
            );
        }

        @Override
        public void write(@NotNull ConfigurationHolder<?> holder, @NotNull UserProfile value) {
            ConfigureSection conf = holder.config();
            conf.set("name", value.getName());
            conf.set("email", value.getEmail());
            conf.set("phone", value.getPhone());
            try {
                holder.save();
            } catch (Exception e) {
                e.printStackTrace();
            }
        }

        @Override
        public UUID extractKeyFromFilename(@NotNull String fileName) {
            return UUID.fromString(fileName);
        }

        @Override
        public ConfigurationHolder<?> loadHolder(@NotNull File file) {
            return YAMLConfigFactory.from(file).build();
        }
    }


}
