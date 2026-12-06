package at.esoren.vystormpaddock;

import java.util.List;

record ChestPage<T>(List<T> entries, int number, boolean hasNext) {
    static <T> ChestPage<T> of(List<T> entries, int requested) {
        int last = Math.max(0, (entries.size() - 1) / 45);
        int page = Math.clamp(requested, 0, last);
        int start = page * 45;
        return new ChestPage<>(List.copyOf(entries.subList(start, Math.min(start + 45, entries.size()))), page, page < last);
    }
}
