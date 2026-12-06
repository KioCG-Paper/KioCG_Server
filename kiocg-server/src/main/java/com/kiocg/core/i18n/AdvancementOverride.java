package com.kiocg.core.i18n;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.logging.LogUtils;
import com.mojang.serialization.JsonOps;
import net.minecraft.advancements.Advancement;
import net.minecraft.advancements.DisplayInfo;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentSerialization;
import net.minecraft.resources.Identifier;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;

import java.io.Reader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

public final class AdvancementOverride {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final String FILE_DIRECTORY = "translations/overrides";
    private static final String FILE_NAME = "advancements.json";
    private static final String FILE_PATH = FILE_DIRECTORY + '/' + FILE_NAME;
    private static volatile Map<Identifier, DisplayOverride> overrides = Map.of();

    private AdvancementOverride() {
    }

    /**
     * 重新读取覆盖文件。由进度加载流程调用，所以改文件后 /reload 也能生效。
     */
    public static void reload() {
        TranslationService.releaseBundledFile(FILE_PATH, LOGGER);
        Path path = Path.of(FILE_PATH);
        if (Files.notExists(path)) {
            LOGGER.warn("Missing advancement override file {}", path.getFileName());
            LOGGER.info("Keeping previously loaded {} overrides", overrides.size());
            return;
        }

        try (Reader reader = Files.newBufferedReader(path)) {
            Map<Identifier, DisplayOverride> parsed = new HashMap<>();
            JsonObject root = JsonParser.parseReader(reader).getAsJsonObject();
            for (Map.Entry<String, JsonElement> entry : root.entrySet()) {
                Identifier id = Identifier.tryParse(entry.getKey());
                if (id == null || !entry.getValue().isJsonObject()) {
                    if (id != null && overrides.containsKey(id)) {
                        parsed.putIfAbsent(id, overrides.get(id));
                    }
                    LOGGER.warn("Ignoring invalid advancement override entry {}", entry.getKey());
                    continue;
                }

                JsonObject object = entry.getValue().getAsJsonObject();
                parsed.put(id, new DisplayOverride(
                        parseComponent(object.get("title"), id, "title"),
                        parseComponent(object.get("description"), id, "description")
                ));
            }

            overrides = Map.copyOf(parsed);
            LOGGER.info("Loaded {} advancement display overrides.", parsed.size());
        } catch (Exception exception) {
            LOGGER.warn("Failed to read advancement override file {}", path.getFileName(), exception);
            LOGGER.info("Keeping previously loaded {} overrides", overrides.size());
        }
    }

    /**
     * 把配置的标题/描述套到对应进度上，其余字段（图标、类型、toast 等）原样保留。
     */
    public static Map<Identifier, Advancement> apply(final Map<Identifier, Advancement> advancements) {
        Map<Identifier, DisplayOverride> current = overrides;
        if (current.isEmpty()) {
            return advancements;
        }

        for (Map.Entry<Identifier, DisplayOverride> entry : current.entrySet()) {
            Advancement advancement = advancements.get(entry.getKey());
            if (advancement == null) {
                LOGGER.warn("Unknown advancement for display override {}", entry.getKey());
                continue;
            }
            DisplayInfo displayInfo = advancement.display().orElse(null);
            if (displayInfo == null) {
                LOGGER.warn("Advancement {} has no display to override", entry.getKey());
                continue;
            }

            DisplayOverride override = entry.getValue();
            DisplayInfo display = new DisplayInfo(
                    displayInfo.getIcon(),
                    override.title() != null ? override.title() : displayInfo.getTitle(),
                    override.description() != null ? override.description() : displayInfo.getDescription(),
                    displayInfo.getBackground(),
                    displayInfo.getType(),
                    displayInfo.shouldShowToast(),
                    displayInfo.shouldAnnounceChat(),
                    displayInfo.isHidden()
            );
            advancements.put(entry.getKey(), new Advancement(
                    advancement.parent(),
                    Optional.of(display),
                    advancement.rewards(),
                    advancement.criteria(),
                    advancement.requirements(),
                    advancement.sendsTelemetryEvent()
            ));
        }

        return advancements;
    }

    private static @Nullable Component parseComponent(final @Nullable JsonElement element, final Identifier id, final String field) {
        if (element == null) {
            return null;
        }

        Component component = ComponentSerialization.CODEC.parse(JsonOps.INSTANCE, element).result().orElse(null);
        if (component == null) {
            LOGGER.warn("Invalid {} component in advancement override {}", field, id);
        }

        return component;
    }

    private record DisplayOverride(@Nullable Component title, @Nullable Component description) {
    }
}
