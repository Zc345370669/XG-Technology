package dev.arglasses.client.camera;

/** 原始摄像画幅统一映射到纹理和标记。坐标以内左上为原点。 */
record FeedViewport(int x, int y, int width, int height, float u0, float v0, float u1, float v1) {
    static FeedViewport nativeView(int x, int y, int width, int height) {
        return new FeedViewport(x, y, width, height, 0, 0, 1, 1);
    }

    static FeedViewport create(int x, int y, int width, int height, float aspect, boolean crop) {
        float canvas = width / (float)height;
        if (crop) {
            float marginX = (1 - Math.min(1, canvas / aspect)) * .5f;
            float marginY = (1 - Math.min(1, aspect / canvas)) * .5f;
            return new FeedViewport(x, y, width, height, marginX, marginY, 1 - marginX, 1 - marginY);
        }
        int w = Math.min(width, Math.round(height * aspect)), h = Math.min(height, Math.round(width / aspect));
        return nativeView(x + (width - w) / 2, y + (height - h) / 2, w, h);
    }

    int mapX(float u) { return x + Math.round((u - u0) / (u1 - u0) * width); }
    int mapY(float v) { return y + Math.round((v - v0) / (v1 - v0) * height); }
}
