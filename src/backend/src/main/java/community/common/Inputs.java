package community.common;

import java.util.List;
import java.util.Map;
import java.util.Set;
import jakarta.servlet.http.HttpServletRequest;

public class Inputs {
    private Inputs() {}

    public static long id(String input) {
        if (input == null || !input.matches("[0-9]+")) throw ApiException.invalid();
        try {
            long id = Long.parseLong(input);
            if (id <= 0) throw ApiException.invalid();
            return id;
        } catch (NumberFormatException error) {
            throw ApiException.invalid();
        }
    }

    public static String text(Object value, int limit, boolean trim) {
        if (!(value instanceof String input)) throw ApiException.invalid();
        String result = trim ? input.strip() : input;
        if (result.isBlank() || result.codePointCount(0, result.length()) > limit) throw ApiException.invalid();
        return result;
    }

    public static boolean flag(Object value) {
        if (!(value instanceof Boolean flag)) throw ApiException.invalid();
        return flag;
    }

    public static void keys(Map<String, Object> input, Set<String> allowed) {
        if (input == null || !allowed.containsAll(input.keySet())) throw ApiException.invalid();
    }

    public static void queryKeys(HttpServletRequest request, Set<String> allowed) {
        if (!allowed.containsAll(request.getParameterMap().keySet())
                || request.getParameterMap().values().stream().anyMatch(values -> values.length != 1)) {
            throw ApiException.invalid();
        }
    }

    public static void requireNoBody(byte[] body) {
        if (body != null && body.length != 0) throw ApiException.invalid();
    }

    public record Paging(int page, int pageSize) {
        public Paging {
            if (page < 1 || pageSize < 1 || pageSize > 50) throw ApiException.invalid();
        }
        public long offset() { return (long) (page - 1) * pageSize; }
        public int limit() { return pageSize + 1; }
        public <T> Page<T> result(List<T> items) {
            boolean hasNext = items.size() > pageSize;
            return new Page<>(items.subList(0, Math.min(pageSize, items.size())), page, pageSize, hasNext);
        }
    }

    public record Page<T>(List<T> items, int page, int pageSize, boolean hasNext) {}
}
