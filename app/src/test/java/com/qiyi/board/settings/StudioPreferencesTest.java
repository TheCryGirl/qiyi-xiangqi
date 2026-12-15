package com.qiyi.board.settings;

import static org.junit.Assert.*;
import org.junit.Test;

public class StudioPreferencesTest {
    @Test public void inheritIsIndependentEvenForCustomDepthAndHash() {
        SearchSettings original=new SearchSettings().setMode(SearchSettings.Mode.DEPTH).setDepth(19).setHashMb(64);
        SearchSettings snapshot=StudioPreferences.budget(original,0);
        assertNotSame(original,snapshot); assertEquals(19,snapshot.depth());
        assertEquals(64,snapshot.hashMb());assertEquals("深度 19",StudioPreferences.label(snapshot));
        snapshot.setMode(SearchSettings.Mode.TIME).setMultiPv(5);
        assertEquals(SearchSettings.Mode.DEPTH,original.mode());assertEquals(1,original.multiPv());
    }
    @Test public void quickChoiceChangesOnlyLocalTimeAndNeverRoundsMilliseconds(){
        SearchSettings main=new SearchSettings().setMoveTimeMs(1750).setThreads(3);
        assertEquals("1750 毫秒",StudioPreferences.label(main));
        for(int ms:new int[]{1000,3000,5000,10000}){
            SearchSettings next=StudioPreferences.budget(main,ms);
            assertEquals(ms,next.moveTimeMs());assertEquals(3,next.threads());
            assertEquals(ms/1000+" 秒",StudioPreferences.label(next));
            assertEquals(1750,main.moveTimeMs());
        }
    }
    @Test public void corruptPresetCannotOverrideTheMainBudget(){
        SearchSettings main=new SearchSettings().setMode(SearchSettings.Mode.DEPTH).setDepth(9);
        for(int bad:new int[]{-1,500,3001,70000,Integer.MAX_VALUE}){
            assertEquals("深度 9",StudioPreferences.label(StudioPreferences.budget(main,bad)));
        }
    }
    @Test public void privateThemeStoreMatchesAndroidLocalNameWithDistinctApplicationId(){
        assertEquals("com.qiyi.board.MainActivity", StudioPreferences.themeFile("com.qiyi.xiangqi","com.qiyi.board.MainActivity"));
        assertEquals("MainActivity",StudioPreferences.themeFile("com.qiyi.board","com.qiyi.board.MainActivity"));
    }
}
