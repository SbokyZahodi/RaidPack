package dev.projecty.launcher;

import java.nio.file.*;
import java.util.*;

public final class Main {
    private Main() { }
    public static void main(String[] args) {
        try {
            if (args.length == 0) args = new String[]{"help"};
            if (args[0].equals("bridge")) {
                new CoreBridge(Bootstrap.load(), Settings.load(), System.out).serve(System.in); return;
            }
            String command = args[0];
            switch (command) {
                case "help" -> System.out.println("""
                        Project Y Launcher Core 0.2.0
                        Desktop application: Electron executable. No arguments: CLI help.
                        check <data-dir> <alpha|stable>    verify signed channel, print release
                        install <data-dir> <alpha|stable>  install without launching the game
                        verify <data-dir>                  verify managed files, preserve saves
                        diagnose <data-dir> <output.json> export non-secret version/verification report
                        inventory <game-dir> <out.json>   read-only file inventory, NOT an approved player lock
                        template <accepted-projecty-world> <new-payload-dir>  export clean derivative; never modify source
                        keygen <private.key> <public.txt> create Ed25519 publisher keys (keep private outside Git)
                        sign <document.json> <private.key> <output.signed.json>
                        pack <payload-dir> <player-lock.json> <draft-release.json> <new-output-dir> <https-base-url>
                        channel <release.json> <https-release-url> <valid-days> <output.json>
                        Bootstrap: -Dprojecty.bootstrap=<publisher configuration path>
                        This CLI has no game launch command.
                        """);
                case "check", "install" -> {
                    require(args, 3); Path root = Path.of(args[1]).toAbsolutePath().normalize(); Net net = new Net();
                    try (InstallLock ignored = InstallLock.acquire(root)) {
                        new Installer(root, net, p -> { }).recover();
                    }
                    Release release = new Feed(net, Bootstrap.load()).latest(args[2], root.resolve("launcher-state"));
                    if (command.equals("check")) System.out.println(Json.GSON.toJson(Map.of("release", release.id(), "map", release.map())));
                    else new Installer(root, net, p -> System.out.println(p.phase() + " · " + p.detail())).install(release);
                }
                case "verify" -> {
                    require(args, 2); var broken = new Installer(Path.of(args[1]), new Net(), p -> { }).verify();
                    if (!broken.isEmpty()) throw new java.io.IOException("Не прошли проверку: " + String.join(", ", broken));
                    System.out.println("Все управляемые файлы проверены");
                }
                case "diagnose" -> {
                    require(args, 3); Installer installer = new Installer(Path.of(args[1]), new Net(), p -> { });
                    var broken = installer.verify(); var state = installer.current();
                    Json.write(Path.of(args[2]), Map.of("launcher", "0.2.0", "os", System.getProperty("os.name"), "arch", System.getProperty("os.arch"),
                            "release", state == null ? "none" : state.release().id(), "broken", broken));
                }
                case "inventory" -> { require(args, 3); Path output = Path.of(args[2]); if (Files.exists(output)) throw new java.io.IOException("Файл уже существует"); Json.write(output, Publisher.inventory(Path.of(args[1]))); }
                case "keygen" -> { require(args, 3); Publisher.keygen(Path.of(args[1]), Path.of(args[2])); }
                case "template" -> { require(args, 3); Publisher.template(Path.of(args[1]), Path.of(args[2])); }
                case "sign" -> { require(args, 4); Publisher.sign(Path.of(args[1]), Path.of(args[2]), Path.of(args[3])); }
                case "pack" -> { require(args, 6); Publisher.pack(Path.of(args[1]), Path.of(args[2]), Path.of(args[3]), Path.of(args[4]), args[5]); }
                case "channel" -> { require(args, 5); Publisher.channel(Path.of(args[1]), args[2], Integer.parseInt(args[3]), Path.of(args[4])); }
                default -> throw new IllegalArgumentException("Неизвестная команда. Используйте help");
            }
        } catch (Exception e) {
            System.err.println("Project Y: " + (e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage()));
            System.exit(1);
        }
    }
    private static void require(String[] args, int count) { if (args.length != count) throw new IllegalArgumentException("Неверные аргументы. Используйте help"); }
}
