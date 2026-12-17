package org.petero.droidfish;

import android.content.SharedPreferences;
import android.os.Bundle;

import org.petero.droidfish.gamelogic.DroidChessController;
import org.petero.droidfish.gamelogic.Game;

import java.util.UUID;

/** Reconcile Android's per-task snapshot with the most recent paused game. */
final class GameStateStore {
    private static final String DATA = "gameState";
    private static final String VERSION = "gameStateVersion";
    private static final String TOKEN = "gameStateT";
    private static final String INSTANCE = "gameStateInstance";
    private static final String SUPERSEDES = "gameStateSupersedes";

    private final SharedPreferences preferences;
    private final ObjectCache cache;
    private String instance;

    GameStateStore(SharedPreferences preferences, ObjectCache cache) {
        this.preferences = preferences;
        this.cache = cache;
    }

    void saveInstance(Bundle state, byte[] data) {
        instance = UUID.randomUUID().toString();
        state.putString(INSTANCE, instance);
        state.putByteArray(TOKEN, cache.storeBytes(data));
        state.putInt(VERSION, Game.STATE_VERSION);
    }

    void persist(byte[] data) {
        if (data == null) return; // Keep the last good game if serialization failed.
        preferences.edit().putString(DATA, encode(data))
                .putInt(VERSION, Game.STATE_VERSION)
                .putString(SUPERSEDES, instance).apply();
    }

    void restore(Bundle state, DroidChessController controller) {
        // A background reply can supersede this particular instance. A save
        // from another task must not displace an intact task snapshot.
        instance = state == null ? null : state.getString(INSTANCE);
        boolean newer = instance != null && instance.equals(preferences.getString(SUPERSEDES, null));
        if (newer && restorePreferences(controller))
            return;
        if (state != null && restoreInstance(state, controller))
            return;
        if (!newer)
            restorePreferences(controller);
    }

    private boolean restoreInstance(Bundle state, DroidChessController controller) {
        byte[] token = state.getByteArray(TOKEN);
        if (token == null || token.length == 0) return false;
        byte[] data;
        try {
            data = cache.retrieveBytes(token);
        } catch (NumberFormatException malformedToken) {
            return false;
        }
        return data != null && controller.fromByteArray(data, state.getInt(VERSION, 1));
    }

    private boolean restorePreferences(DroidChessController controller) {
        byte[] data = decode(preferences.getString(DATA, null));
        return data != null && controller.fromByteArray(data, preferences.getInt(VERSION, 1));
    }

    // Keep the original preference encoding so older games can still be read.
    private static byte[] decode(String str) {
        if (str == null || str.isEmpty() || str.length() % 2 != 0)
            return null;
        int nBytes = str.length() / 2;
        byte[] ret = new byte[nBytes];
        for (int i = 0; i < nBytes; i++) {
            int c1 = str.charAt(i * 2) - 'A';
            int c2 = str.charAt(i * 2 + 1) - 'A';
            if (c1 < 0 || c1 > 15 || c2 < 0 || c2 > 15)
                return null;
            ret[i] = (byte)(c1 * 16 + c2);
        }
        return ret;
    }

    private static String encode(byte[] data) {
        StringBuilder ret = new StringBuilder(data.length * 2);
        for (int b : data) {
            if (b < 0) b += 256;
            char c1 = (char)('A' + (b / 16));
            char c2 = (char)('A' + (b & 15));
            ret.append(c1);
            ret.append(c2);
        }
        return ret.toString();
    }
}
