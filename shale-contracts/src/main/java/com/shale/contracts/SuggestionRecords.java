package com.shale.contracts;

import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

public interface SuggestionRecords {
    public enum Category { CASE, CONTACT, ORGANIZATION, USER, TASK, CALENDAR_EVENT, DELETED_CASE }

    public record Row(Category category, long id, String name, String detail, int rank) { }

    public record Result(List<Row> rows, boolean failed) {
        public Result { rows = List.copyOf(rows); }
    }

    Result search(int tenant, String query, boolean deleted, int perCategory, int total,
            Category only, Long id, BooleanSupplier current, Consumer<Runnable> cancellation);
}
