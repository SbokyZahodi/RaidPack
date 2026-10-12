package com.example.examplemod.client.vegetation;

/** Square buddy allocator. Locations stay fixed until released, including across LOD changes. */
final class GrassAtlasLayout {
    record Slot(int x, int y, int size) { }
    private final Node root;

    GrassAtlasLayout(int size) {
        if (size <= 0 || (size & (size - 1)) != 0) throw new IllegalArgumentException("Atlas size must be a power of two");
        root = new Node(0, 0, size);
    }

    Slot allocate(int size) {
        if (size <= 0) throw new IllegalArgumentException("Empty atlas allocation");
        return root.allocate(size);
    }

    void release(Slot slot) { root.release(slot); }

    private static final class Node {
        final Slot slot;
        Node[] children;
        boolean used;

        Node(int x, int y, int size) { slot = new Slot(x, y, size); }

        Slot allocate(int size) {
            if (used || size > slot.size) return null;
            if (children == null) {
                if (size > slot.size / 2) { used = true; return slot; }
                int half = slot.size / 2;
                children = new Node[] {new Node(slot.x, slot.y, half), new Node(slot.x + half, slot.y, half),
                        new Node(slot.x, slot.y + half, half), new Node(slot.x + half, slot.y + half, half)};
            }
            for (Node child : children) {
                Slot result = child.allocate(size);
                if (result != null) return result;
            }
            return null;
        }

        void release(Slot released) {
            if (slot.equals(released)) {
                if (!used) throw new IllegalStateException("Atlas slot already free");
                used = false;
                return;
            }
            if (children == null) throw new IllegalArgumentException("Unknown atlas slot");
            for (Node child : children) {
                Slot area = child.slot;
                if (released.x >= area.x && released.x < area.x + area.size
                        && released.y >= area.y && released.y < area.y + area.size) {
                    child.release(released);
                    boolean empty = true;
                    for (Node sibling : children) empty &= !sibling.used && sibling.children == null;
                    if (empty) children = null;
                    return;
                }
            }
            throw new IllegalArgumentException("Atlas slot outside page");
        }
    }
}
