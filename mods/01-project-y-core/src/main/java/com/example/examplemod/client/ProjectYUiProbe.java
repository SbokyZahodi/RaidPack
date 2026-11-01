package com.example.examplemod.client;

import com.example.examplemod.ExampleMod;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractSelectionList;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.events.ContainerEventHandler;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.Screen;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.IdentityHashMap;
import java.util.Map;

/**
 * Temporary diagnostic: writes one geometry report per themed screen into
 * {@code projecty-ui-probe.txt} in the game directory. Removed once the widget
 * layer is verified in game.
 */
final class ProjectYUiProbe {
    private static final int FILE_LIMIT = 10;

    private static final Map<Screen, Boolean> SEEN = new IdentityHashMap<>();
    private static StringBuilder frame = new StringBuilder();
    private static int written;

    private ProjectYUiProbe() {
    }

    static void beginFrame() {
        frame = new StringBuilder();
    }

    static void plate(AbstractWidget widget, int left, int top, int right, int bottom) {
        frame.append("  plate ").append(widget.getClass().getSimpleName())
                .append(" rect=").append(left).append(',').append(top)
                .append(' ').append(right - left).append('x').append(bottom - top)
                .append(" right/bottom=").append(right).append(',').append(bottom)
                .append(" msg=").append(message(widget)).append('\n');
    }

    static void dump(Screen screen) {
        if (written >= FILE_LIMIT || SEEN.put(screen, Boolean.TRUE) != null) {
            return;
        }
        written++;
        Minecraft minecraft = Minecraft.getInstance();
        StringBuilder out = new StringBuilder(4096);
        out.append("=== ").append(screen.getClass().getName())
                .append(" title=").append(screen.getTitle().getString()).append('\n');
        out.append("  screen=").append(screen.width).append('x').append(screen.height)
                .append(" window=").append(minecraft.getWindow().getWidth()).append('x')
                .append(minecraft.getWindow().getHeight())
                .append(" guiScale=").append(minecraft.getWindow().getGuiScale())
                .append(" scaled=").append(minecraft.getWindow().getGuiScaledWidth()).append('x')
                .append(minecraft.getWindow().getGuiScaledHeight()).append('\n');
        out.append("  children=").append(screen.children().size()).append('\n');
        for (GuiEventListener child : screen.children()) {
            out.append("    ").append(describe(child));
            if (child instanceof ContainerEventHandler container) {
                for (GuiEventListener row : container.children()) {
                    out.append("      ").append(describe(row));
                    if (row instanceof ContainerEventHandler nested) {
                        for (GuiEventListener leaf : nested.children()) {
                            out.append("        ").append(describe(leaf));
                        }
                    }
                }
            }
        }
        out.append(frame);
        out.append('\n');
        try {
            Path file = minecraft.gameDirectory.toPath().resolve("projecty-ui-probe.txt");
            Files.writeString(file, out.toString(), StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (Throwable failure) {
            ExampleMod.LOGGER.warn("Project Y: cannot write the UI probe", failure);
        }
    }

    private static String describe(GuiEventListener listener) {
        StringBuilder line = new StringBuilder();
        line.append(listener.getClass().getSimpleName());
        if (listener instanceof AbstractWidget widget) {
            line.append(" rect=").append(widget.getX()).append(',').append(widget.getY())
                    .append(' ').append(widget.getWidth()).append('x').append(widget.getHeight())
                    .append(" active=").append(widget.active)
                    .append(" visible=").append(widget.visible)
                    .append(" msg=").append(message(widget));
        }
        if (listener instanceof AbstractSelectionList<?> list) {
            line.append(" list=").append(list.getLeft()).append(',').append(list.getTop())
                    .append(' ').append(list.getRight()).append(',').append(list.getBottom())
                    .append(" rowWidth=").append(list.getRowWidth())
                    .append(" entries=").append(list.children().size());
        }
        return line.append('\n').toString();
    }

    private static String message(AbstractWidget widget) {
        return widget.getMessage().getString();
    }
}
