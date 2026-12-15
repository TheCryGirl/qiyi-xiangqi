package com.qiyi.board.settings;

/** Per-tab presets must never change the chess table's persisted search settings. */
public final class StudioPreferences {
    private StudioPreferences() {}
    public static String themeFile(String applicationId,String className){
        String prefix=applicationId+".";
        return className.startsWith(prefix)?className.substring(prefix.length()):className;
    }
    public static SearchSettings budget(SearchSettings main,int millis){
        SearchSettings copy=main.copy();
        return switch(millis){
            case 1000,3000,5000,10000 -> copy.setMode(SearchSettings.Mode.TIME).setMoveTimeMs(millis);
            default -> copy;
        };
    }
    public static String label(SearchSettings s){
        if(s.mode()==SearchSettings.Mode.DEPTH)return "深度 "+s.depth();
        int ms=s.moveTimeMs();return ms%1000==0?ms/1000+" 秒":ms+" 毫秒";
    }
}
