package dev.arglasses.projection;

public final class ProjectionGate {
    private ProjectionGate() {}

    public static boolean visible(boolean equipped, boolean firstPerson, boolean spectator, boolean hideGui) {
        return equipped && firstPerson && !spectator && !hideGui;
    }
}
