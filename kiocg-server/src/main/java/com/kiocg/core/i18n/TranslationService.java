package com.kiocg.core.i18n;

import com.mojang.logging.LogUtils;
import net.minecraft.core.component.DataComponents;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.*;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemLore;
import org.slf4j.Logger;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.stream.Stream;

public final class TranslationService {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final String DIRECTORY_NAME = "translations";
    private static final String OVERRIDE_FILE = "__override__.json";
    private static final String OVERRIDE_PATH = DIRECTORY_NAME + '/' + OVERRIDE_FILE;
    private static final String RESOURCE_ROOT = "/configurations/";
    private static final Comparator<Path> FILE_ORDER = Comparator
            .comparing(TranslationService::isOverrideFile)
            .thenComparing(path -> path.getFileName().toString());
    private static volatile Map<String, String> translations = Map.of();

    private TranslationService() {
    }

    /**
     * 重新读取汉化文件。由进度加载流程调用，所以改文件后 /reload 也能生效。
     */
    public static void reload() {
        // 数据包在 MinecraftServer 实例创建之前就会加载，这里不能用 MinecraftServer#getServerDirectory()
        // （此时 MinecraftServer.getServer() 还是 null）；服务端根目录就是进程工作目录。
        Path directory = Path.of(DIRECTORY_NAME);
        releaseBundledFile(OVERRIDE_PATH, LOGGER);

        List<Path> files;
        try (Stream<Path> entries = Files.list(directory)) {
            files = entries.filter(Files::isRegularFile)
                    .filter(TranslationService::isTranslationFile)
                    .sorted(FILE_ORDER)
                    .toList();
        } catch (IOException exception) {
            LOGGER.warn("Failed to list translation directory", exception);
            LOGGER.info("Keeping previously loaded {} translations", translations.size());
            return;
        }

        Map<String, String> merged = new HashMap<>();
        for (Path file : files) {
            try (InputStream stream = Files.newInputStream(file)) {
                Language.loadFromJson(stream, merged::put);
            } catch (Exception exception) {
                LOGGER.warn("Failed to read translation file {}", file.getFileName(), exception);
                LOGGER.info("Keeping previously loaded {} translations", translations.size());
                return;
            }
        }

        translations = Map.copyOf(merged);
        LOGGER.info("Loaded {} translations from {} files.", merged.size(), files.size());
    }

    /**
     * 给 Component 里能在汉化文件里找到的 translate key 挂上中文 fallback。
     * 找不到译文的（原版 key、物品/方块名等）原样保留，交给客户端按自己的语言解析。
     */
    public static Component translate(final Component component) {
        Map<String, String> map = translations;
        return map.isEmpty() ? component : translate(component, map);
    }

    /**
     * 翻译物品上会显示给玩家的文本（自定义名称、物品名、lore），
     * 用于进度奖励里的奖杯之类：它们把内容写在 custom_name/lore 里。
     */
    public static void translate(final ItemStack stack) {
        Map<String, String> map = translations;
        if (map.isEmpty()) {
            return;
        }

        Component customName = stack.get(DataComponents.CUSTOM_NAME);
        if (customName != null) {
            stack.set(DataComponents.CUSTOM_NAME, translate(customName, map));
        }

        Component itemName = stack.get(DataComponents.ITEM_NAME);
        if (itemName != null) {
            stack.set(DataComponents.ITEM_NAME, translate(itemName, map));
        }

        ItemLore lore = stack.get(DataComponents.LORE);
        if (lore != null) {
            stack.set(DataComponents.LORE, new ItemLore(lore.lines().stream().map(line -> translate(line, map)).toList()));
        }
    }

    private static Component translate(final Component input, final Map<String, String> translations) {
        ComponentContents contents = input.getContents();
        MutableComponent result;
        if (contents instanceof TranslatableContents translatable) {
            String translation = translations.get(translatable.getKey());
            String fallback = translation != null ? translation : translatable.getFallback();
            Object[] args = translateArgs(translatable.getArgs(), translations);
            result = Component.translatableWithFallback(translatable.getKey(), fallback, args);
        } else {
            result = MutableComponent.create(contents);
        }

        Style style = input.getStyle();
        if (style.getHoverEvent() instanceof HoverEvent.ShowText(Component value)) {
            style = style.withHoverEvent(new HoverEvent.ShowText(translate(value, translations)));
        }
        result.setStyle(style);
        for (Component sibling : input.getSiblings()) {
            result.append(translate(sibling, translations));
        }

        return result;
    }

    private static Object[] translateArgs(final Object[] args, final Map<String, String> translations) {
        if (args.length == 0) {
            return args;
        }

        Object[] translated = new Object[args.length];
        for (int i = 0; i < args.length; i++) {
            Object arg = args[i];
            translated[i] = arg instanceof Component component ? translate(component, translations) : arg;
        }

        return translated;
    }

    /**
     * 把内置在 configurations/&lt;name&gt; 的默认文件释放到服务端根目录的 &lt;name&gt;，已存在的文件不会被覆盖。
     */
    static void releaseBundledFile(final String name, final Logger logger) {
        Path target = Path.of(name);
        if (!Files.notExists(target)) {
            return;
        }

        try {
            Files.createDirectories(target.toAbsolutePath().getParent());
            try (InputStream stream = TranslationService.class.getResourceAsStream(RESOURCE_ROOT + name)) {
                if (stream == null) {
                    logger.warn("Missing bundled configuration {}", name);
                    return;
                }

                Files.copy(stream, target);
                logger.info("Created default configuration {}", name);
            }
        } catch (IOException exception) {
            logger.warn("Failed to create default configuration {}", name, exception);
        }
    }

    private static boolean isTranslationFile(final Path path) {
        return path.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".json");
    }

    private static boolean isOverrideFile(final Path path) {
        return path.getFileName().toString().equalsIgnoreCase(OVERRIDE_FILE);
    }
}
