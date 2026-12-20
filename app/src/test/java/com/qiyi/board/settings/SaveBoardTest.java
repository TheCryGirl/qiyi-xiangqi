package com.qiyi.board.settings;

import android.content.SharedPreferences;
import java.lang.reflect.Proxy;
import java.util.HashMap;
import java.util.Map;
import org.junit.Test;
import static org.junit.Assert.*;

/** Simulate the Android preferences boundary, not the application's key mapping. */
public class SaveBoardTest {
    @Test public void missingOrMalformedGameDataDoesNotLookLikeFirstLaunch() {
        Map<String, Object> existing = new HashMap<>();
        SharedPreferences prefs = (SharedPreferences) Proxy.newProxyInstance(getClass().getClassLoader(),
                new Class[]{SharedPreferences.class}, (proxy, method, args) -> {
            if (!method.getName().equals("getString")) throw new AssertionError(method);
            return (String) existing.getOrDefault(args[0], args[1]);
        });
        SearchSettingsStore store = new SearchSettingsStore(prefs);
        assertFalse(store.needsXiangqiArchiveProtection());
        existing.put("xiangqi.notation", "炮二平五");
        assertTrue(store.needsXiangqiArchiveProtection());
        existing.put("xiangqi.fen", "");
        assertTrue(store.needsXiangqiArchiveProtection());
        existing.put("xiangqi.fen", 42);
        assertNull(store.xiangqiFen());
        assertTrue(store.needsXiangqiArchiveProtection());
        assertEquals("炮二平五", store.xiangqiNotation());
        existing.put("xiangqi.fen", com.qiyi.board.model.Fen.initialFen());
        existing.put("xiangqi.notation", false);
        assertTrue(store.needsXiangqiArchiveProtection());
        existing.remove("xiangqi.notation");
        assertFalse(store.needsXiangqiArchiveProtection());
        existing.put("xiangqi.play_mode", 0);
        assertTrue(store.needsXiangqiArchiveProtection());
    }

    @Test public void writesOneSnapshotAndToleratesBadSettingTypes() {
        Map<String,Object> saved = new HashMap<>(), draft = new HashMap<>();
        int[] commits = {0};
        ClassLoader loader = getClass().getClassLoader();
        SharedPreferences.Editor editor = (SharedPreferences.Editor) Proxy.newProxyInstance(loader,
                new Class[]{SharedPreferences.Editor.class}, (proxy,m,args) -> {
            if (m.getName().equals("putString")) { draft.put((String)args[0], args[1]); return proxy; }
            if (m.getName().equals("apply")) { saved.putAll(draft); draft.clear(); commits[0]++; return null; }
            throw new AssertionError(m);
        });
        SharedPreferences prefs = (SharedPreferences) Proxy.newProxyInstance(loader,
                new Class[]{SharedPreferences.class}, (proxy,m,args) -> {
            if (m.getName().equals("edit")) return editor;
            Object value = saved.getOrDefault(args[0], args[1]);
            if (m.getName().equals("getString")) return (String)value;
            if (m.getName().equals("getInt")) return (Integer)value;
            throw new AssertionError(m);
        });
        SearchSettingsStore store = new SearchSettingsStore(prefs);
        SearchSettingsStore.BoardWrite write = store.boardWrite("XIANGQI");
        write.saveXiangqiFen("position");
        write.saveXiangqiNotation("炮二平五");
        write.saveXiangqiPlayModeName("RULE_BASED");
        assertTrue(saved.isEmpty());
        write.apply();
        assertEquals(1, commits[0]);
        assertEquals("position", saved.get("xiangqi.fen"));
        assertEquals("炮二平五", store.xiangqiNotation());
        assertEquals("RULE_BASED", store.xiangqiPlayModeName());
        assertEquals("XIANGQI", store.boardKindName());
        saved.put("search.mode", 11); saved.put("search.depth", "x");
        assertEquals(SearchSettings.DEFAULT_MODE, store.load().mode());
        assertEquals(SearchSettings.DEFAULT_DEPTH, store.load().depth());
    }
}
