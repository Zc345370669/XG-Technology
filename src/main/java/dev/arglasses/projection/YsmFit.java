package dev.arglasses.projection;

import java.util.StringJoiner;

/** 模型 ID + 款式 -> 本地校准参数 -> 头部坐标系。数值异常在配置边界处理。 */
public record YsmFit(float x, float y, float z, float pitch, float yaw, float roll,
                     float scale, float lensDistance, boolean bodyFallback) {
    public YsmFit {
        x = limit(x, 0, -.8f, .8f);
        y = limit(y, .16f, -.8f, .8f);
        z = limit(z, -.24f, -.8f, .8f);
        pitch = limit(pitch, 0, -180, 180);
        yaw = limit(yaw, 0, -180, 180);
        roll = limit(roll, 0, -180, 180);
        scale = limit(scale, .55f, .10f, 1.6f);
        lensDistance = limit(lensDistance, 0, -.35f, .35f);
    }

    private static float limit(float amount, float defaultValue, float low, float high) {
        return Float.isFinite(amount) ? Math.clamp(amount, low, high) : defaultValue;
    }

    public float value(int index) {
        return switch (index) {
            case 0 -> x; case 1 -> y; case 2 -> z; case 3 -> pitch;
            case 4 -> yaw; case 5 -> roll; case 6 -> scale; case 7 -> lensDistance;
            default -> throw new IndexOutOfBoundsException(index);
        };
    }

    public YsmFit offset(int index, float step) {
        var values = new float[]{x, y, z, pitch, yaw, roll, scale, lensDistance};
        values[index] += step;
        return of(values, bodyFallback);
    }

    public YsmFit toggleAnchor() { return new YsmFit(x,y,z,pitch,yaw,roll,scale,lensDistance,!bodyFallback); }

    static YsmFit parse(String text) {
        var fields = text.split(",", -1);
        if (fields.length != 9 || !("0".equals(fields[8]) || "1".equals(fields[8]))) return null;
        var values = new float[8];
        for (int i = 0; i < values.length; i++) values[i] = Float.parseFloat(fields[i]);
        return of(values, "1".equals(fields[8]));
    }

    private static YsmFit of(float[] v, boolean estimated) {
        return new YsmFit(v[0],v[1],v[2],v[3],v[4],v[5],v[6],v[7],estimated);
    }

    String encode() {
        var value = new StringJoiner(",");
        for (int i = 0; i < 8; i++) value.add(Float.toString(value(i)));
        return value.add(bodyFallback ? "1" : "0").toString();
    }
}
