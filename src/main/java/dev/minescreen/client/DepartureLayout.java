package dev.minescreen.client;

/** Bounded rows for the departure table, including a one-tile board at 200% font size. */
record DepartureLayout(int header, int firstRow, int capacity, int available, int timeWidth) {
    static DepartureLayout fit(int width, int height, int lineHeight, float requestedHeader) {
        int row = lineHeight * 2 + 3;
        int header = Math.min(height - row - 3,
                Math.min(Math.round(height * 0.40F), Math.max(lineHeight + 5, Math.round(requestedHeader))));
        int first = Math.max(0, header) + 3;
        int available = Math.max(0, height - first);
        return new DepartureLayout(first - 3, first, Math.min(4, available / row), available,
                Math.min(width / 2, Math.clamp(width / 3, 50, 88)));
    }

    int linesAfter(int offset, int lineHeight) {
        return Math.max(0, (available - offset) / lineHeight);
    }
}
