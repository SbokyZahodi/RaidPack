package dev.projecty.launcher;

import java.io.IOException;
import java.nio.file.*;
import java.nio.file.attribute.*;
import java.util.*;

public final class Secrets {
    private Secrets() { }
    public static void protect(Path file) throws IOException {
        AclFileAttributeView view = Files.getFileAttributeView(file, AclFileAttributeView.class);
        if (view != null) {
            UserPrincipal owner = Files.getOwner(file);
            view.setAcl(List.of(AclEntry.newBuilder().setType(AclEntryType.ALLOW).setPrincipal(owner)
                    .setPermissions(EnumSet.allOf(AclEntryPermission.class)).build()));
        } else Files.setPosixFilePermissions(file, PosixFilePermissions.fromString("rw-------"));
    }
    public static void write(Path file, byte[] data) throws IOException {
        Files.createDirectories(file.toAbsolutePath().getParent());
        // ACL is narrowed before any secret is written.
        if (!Files.exists(file)) Files.createFile(file);
        protect(file); Files.write(file, data, StandardOpenOption.TRUNCATE_EXISTING);
    }
}
