package com.usn.labhub.user.hardware;

public final class HardwareStateMachine {
    public static final String PRODUCT_ACTIVE = "ACTIVE";
    public static final String PRODUCT_ARCHIVED = "ARCHIVED";
    public static final String VERSION_DRAFT = "DRAFT";
    public static final String VERSION_PUBLISHED = "PUBLISHED";
    public static final String VERSION_DEPRECATED = "DEPRECATED";

    private HardwareStateMachine() {
    }

    public static void requireProductTransition(String from, String to) {
        if (!PRODUCT_ACTIVE.equals(from) || !PRODUCT_ARCHIVED.equals(to)) {
            throw new IllegalArgumentException(
                    "illegal hardware product transition: " + from + " -> " + to);
        }
    }

    public static void requireVersionTransition(String from, String to) {
        boolean allowed = VERSION_DRAFT.equals(from) && VERSION_PUBLISHED.equals(to)
                || VERSION_PUBLISHED.equals(from) && VERSION_DEPRECATED.equals(to);
        if (!allowed) {
            throw new IllegalArgumentException(
                    "illegal hardware version transition: " + from + " -> " + to);
        }
    }
}
