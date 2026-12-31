package com.brasil57.infrastructure.db;

public final class DataSourceContextHolder {
    private static final ThreadLocal<DataSourceType> CONTEXT = new ThreadLocal<>();

    private DataSourceContextHolder() {}

    public static void set(DataSourceType type) {
        if (type == null) {
            CONTEXT.remove();
        } else {
            CONTEXT.set(type);
        }
    }

    public static DataSourceType get() {
        DataSourceType type = CONTEXT.get();
        return type != null ? type : DataSourceType.PRIMARY;
    }

    public static void clear() {
        CONTEXT.remove();
    }
}
