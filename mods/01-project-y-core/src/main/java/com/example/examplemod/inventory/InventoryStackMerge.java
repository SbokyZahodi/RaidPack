package com.example.examplemod.inventory;

import java.util.List;

/** Consolidates in destination priority order without moving stack identities. */
final class InventoryStackMerge {
    private InventoryStackMerge() {
    }

    static <T> boolean merge(List<T> stacks, Access<T> access) {
        boolean changed = false;
        for (int target = 0; target < stacks.size(); target++) {
            T destination = stacks.get(target);
            if (access.count(destination) <= 0 || access.limit(destination) <= 1) {
                continue;
            }
            // Only drain later entries. Searching earlier entries would undo
            // previous merges and move the surviving icon to another slot.
            for (int source = target + 1; source < stacks.size(); source++) {
                int space = access.limit(destination) - access.count(destination);
                if (space <= 0) {
                    break;
                }
                T incoming = stacks.get(source);
                if (access.count(incoming) <= 0 || !access.compatible(destination, incoming)) {
                    continue;
                }
                int moved = Math.min(space, access.count(incoming));
                access.transfer(destination, incoming, moved);
                access.setCount(destination, access.count(destination) + moved);
                access.setCount(incoming, access.count(incoming) - moved);
                changed = true;
            }
        }
        return changed;
    }

    interface Access<T> {
        int count(T stack);
        int limit(T stack);
        boolean compatible(T first, T second);
        /**
         * Moves the ownership of {@code amount} units before their counts
         * change. Deliberately not optional: an access that forgot the hook
         * would silently drop the ownership of every merged unit.
         */
        void transfer(T destination, T incoming, int amount);
        void setCount(T stack, int count);
    }
}
