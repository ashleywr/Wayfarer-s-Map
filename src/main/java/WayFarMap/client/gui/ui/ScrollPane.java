package WayFarMap.client.gui.ui;

/** Whole-row scrolling with shared clipping, hit testing and scrollbar geometry. */
public final class ScrollPane {

    private int first, rows, visible, top, rowHeight;

    public void layout(int rows, int top, int height, int rowHeight) {
        this.rows = rows;
        this.top = top;
        this.rowHeight = rowHeight;
        visible = Math.min(rows, Math.max(0, height / rowHeight));
        scroll(0);
    }

    public void scroll(int by) {
        first = Math.max(0, Math.min(first + by, rows - visible));
    }

    public void reset() {
        first = 0;
    }

    public int first() {
        return first;
    }

    public int end() {
        return first + visible;
    }

    public int y(int index) {
        return top + (index - first) * rowHeight;
    }

    public int row(int y) {
        if (y < top || y >= y(end())) return -1;
        return first + (y - top) / rowHeight;
    }

    private int thumbHeight() {
        return Math.max(4, visible * rowHeight * visible / rows);
    }

    public boolean scrollbar(int mouseY) {
        if (visible == 0 || visible == rows || row(mouseY) < 0) return false;
        int range = visible * rowHeight - thumbHeight();
        int offset = mouseY - top - thumbHeight() / 2;
        first = Math
            .max(0, Math.min(rows - visible, Math.round((float) offset * (rows - visible) / Math.max(1, range))));
        return true;
    }

    public void drawBar(int right) {
        if (visible == 0 || visible == rows) return;
        int height = thumbHeight();
        int y = top + (visible * rowHeight - height) * first / (rows - visible);
        Theme.fill(right - 4, top, right, y(end()), Theme.BORDER);
        Theme.fill(right - 4, y, right, y + height, Theme.ACCENT);
    }
}
