package com.qiyi.board.view;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Source-level contracts for the 3.4.0 rework (the project's existing UI tests use this style). */
public class StudioReworkContractTest {
    private static File root() throws IOException {
        File dir = new File(System.getProperty("qiyi.project.root",
                System.getProperty("user.dir", "."))).getAbsoluteFile();
        for (int i = 0; i < 8 && dir != null; i++) {
            if (new File(dir, "app/src/main/java/com/qiyi/board/MainActivity.java").isFile()) return dir;
            dir = dir.getParentFile();
        }
        throw new IOException("找不到项目根目录");
    }

    private static String main(String path) throws IOException {
        return new String(Files.readAllBytes(new File(root(), path).toPath()), StandardCharsets.UTF_8);
    }

    private static String region(String text, String from, String to) {
        int start = text.indexOf(from);
        int end = text.indexOf(to, start + from.length());
        assertTrue("缺少片段 " + from, start >= 0);
        assertTrue("缺少片段 " + to, end > start);
        return text.substring(start, end);
    }

    @Test public void 选项行使用独立文字列而不是拼接缩放空格() throws IOException {
        String studio = main("app/src/main/java/com/qiyi/board/view/Studio.java");
        String option = main("app/src/main/java/com/qiyi/board/view/OptionRow.java");
        assertFalse(studio.contains("ScaleXSpan"));
        assertFalse(studio.contains("alignRow"));
        assertTrue(studio.contains("public void row(OptionRow row"));
        assertTrue(option.contains("titleView") && option.contains("valueView"));
        assertTrue(option.contains("RowFit.sideBySide"));
        String guide = main("app/src/main/res/layout/activity_guide.xml");
        String practice = main("app/src/main/res/layout/practice_setup.xml");
        for (String id : new String[]{"guide_profile", "guide_policy", "guide_budget", "guide_calibrate"}) {
            assertTrue(guide.contains("com.qiyi.board.view.OptionRow android:id=\"@+id/" + id + "\""));
        }
        for (String id : new String[]{"setup_standard", "setup_photo", "setup_think", "setup_policy"}) {
            assertTrue(practice.contains("com.qiyi.board.view.OptionRow android:id=\"@+id/" + id + "\""));
        }
        assertTrue(main("app/src/main/res/values/guide.xml").contains("跟随下方"));
        assertFalse(main("app/src/main/res/values/guide.xml").contains("跟随棋盘下方"));
        String settings = main("app/src/main/java/com/qiyi/board/view/StudioSettings.java");
        assertTrue(settings.contains("OptionRow row=new OptionRow(host)"));
    }

    @Test public void 切页只有内容入场动画且受系统动画开关约束() throws IOException {
        String studio = main("app/src/main/java/com/qiyi/board/view/Studio.java");
        assertTrue(studio.contains("now-lastOpenAt<250"));
        assertTrue(studio.contains("DIRECTION"));
        assertTrue(studio.contains("overridePendingTransition(0,0)"));
        assertTrue(studio.contains("ValueAnimator.areAnimatorsEnabled()"));
        assertTrue(studio.contains("child==header||child==nav"));
        assertTrue(studio.contains("BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE"));
        assertTrue(studio.contains("overrideActivityTransition(Activity.OVERRIDE_TRANSITION_OPEN,0,0)"));
        assertTrue(main("app/src/main/res/values/themes.xml")
                .contains("android:windowAnimationStyle\">@null"));
        for (String activity : new String[]{"MainActivity.java", "PracticeActivity.java",
                "assist/GuideActivity.java", "ReplayActivity.java"}) {
            assertTrue(activity + " 未关闭窗口动画",
                    main("app/src/main/java/com/qiyi/board/" + activity).contains("Studio.noWindowAnimations(this)"));
        }
    }

    @Test public void 主棋盘按宽度放大并支持全屏退出与恢复() throws IOException {
        String layout = main("app/src/main/res/layout/activity_main.xml");
        assertTrue(layout.contains("android:id=\"@+id/btn_fullscreen\""));
        Matcher frame = Pattern.compile("(?s)<FrameLayout[^>]*@\\+id/board_frame[^>]*>").matcher(layout);
        assertTrue(frame.find());
        String tag = frame.group();
        assertTrue(tag.contains("android:layout_height=\"wrap_content\""));
        assertFalse(tag.contains("android:layout_weight"));
        String main = main("app/src/main/java/com/qiyi/board/MainActivity.java");
        String full = region(main, "private void setBoardFullscreen(", "private void onPrimaryAction(");
        assertTrue(full.contains("Studio.hideSystemBars(this, on)"));
        assertTrue(full.contains("boardView.setReviewMode(on ? false"));
        assertTrue(full.contains("applyBoardRootPadding()"));
        assertTrue(main.contains("if(boardFullscreen)setBoardFullscreen(false)"));
        assertTrue(main.contains("view.findViewById(R.id.btn_fullscreen)") || main.contains("findViewById(R.id.btn_fullscreen)"));
    }

    @Test public void 对练和回放也提供全屏而不重建对局() throws IOException {
        String practice = main("app/src/main/res/layout/activity_practice.xml");
        assertTrue(practice.contains("android:id=\"@+id/practice_fullscreen\""));
        assertTrue(practice.contains("android:id=\"@+id/practice_scroll_content\""));
        String logic = main("app/src/main/java/com/qiyi/board/PracticeActivity.java");
        assertTrue(logic.contains("private void setPracticeFullscreen(boolean on)"));
        assertTrue(logic.contains("Studio.hideSystemBars(this,on)"));
        assertTrue(logic.contains("if(fullscreen)setPracticeFullscreen(false)"));
        String replay = main("app/src/main/res/layout/activity_replay.xml");
        for (String id : new String[]{"replay_board", "replay_seek", "replay_moves_scroll",
                "replay_play", "replay_speed", "replay_trial", "replay_analysis_button",
                "replay_analysis_text", "replay_fullscreen", "replay_follow"}) {
            assertTrue("缺少 " + id, replay.contains("android:id=\"@+id/" + id + "\""));
        }
        String r = main("app/src/main/java/com/qiyi/board/ReplayActivity.java");
        String full = region(r, "private void setReplayFullscreen(", "private void showCursorError(");
        assertTrue(full.contains("listSection.setVisibility(on ? View.GONE : View.VISIBLE)"));
        assertTrue(full.contains("Studio.hideSystemBars(this, on)"));
        String back = region(r, "private void handleBack()", "private void setReplayFullscreen(");
        assertTrue(back.contains("if (fullscreenOn)"));
        assertTrue(back.contains("setReplayFullscreen(false)"));
        assertTrue(back.contains("else if (trialMode)"));
        assertTrue(back.contains("exitTrialMode()"));
    }

    @Test public void 异常存档可单独复制且空棋谱不写剪贴板() throws IOException {
        String main = main("app/src/main/java/com/qiyi/board/MainActivity.java");
        assertTrue(main.contains("protectArchive = store.needsXiangqiArchiveProtection()"));
        assertTrue(main.contains("if (protectArchive) return;"));
        assertTrue(main.contains("copyRecordText(original)"));
        String copy = region(main, "private void copyRecord()", "private void copyRecordText(");
        assertTrue(copy.contains("if (moveLog.isEmpty())"));
        assertTrue(copy.indexOf("return;") > copy.indexOf("moveLog.isEmpty()"));
        assertTrue(copy.indexOf("return;") < copy.indexOf("copyRecordText(recordText())"));
    }

    @Test public void 棋谱中心保留入口和旧版直接落盘() throws IOException {
        String main = main("app/src/main/java/com/qiyi/board/MainActivity.java");
        assertTrue(main.contains("findViewById(R.id.btn_notation).setOnClickListener(v -> showNotationCenter())"));
        for (String label : new String[]{"复盘当前棋局", "粘贴棋谱复盘", "输入单步走法", "复制当前棋谱", "清空棋谱记录"}) {
            assertTrue("棋谱中心缺少 " + label, main.contains(label));
        }
        assertTrue(main.contains("改用旧版输入（直接落盘）"));
        String preview = region(main, "private boolean launchReplayPreview(", "private void showSingleMoveDialog()");
        assertTrue(preview.contains("ReplayImport.prepare(xiangqi, text, fromStandard)"));
        assertTrue(preview.contains("ReplayActivity.EXTRA_TOKENS"));
        assertTrue(main.contains("RecordArchive.matchesStandard(xiangqi, moveLog)"));
        assertTrue(main.contains("private void replayNotation(String transcript, boolean fromInitial)"));
        assertTrue(main.contains("private void showNotationDialog()"));
    }

    @Test public void 回放进度读副本且结束和暂停会停止搜索() throws IOException {
        String replay = main("app/src/main/java/com/qiyi/board/ReplayActivity.java");
        String seek = region(replay, "private void seekToActive(", "private void togglePlayback(");
        assertTrue(seek.contains("cursor.seek(target)"));
        assertTrue(seek.contains("stopAnalysisForPosition()"));
        assertTrue(replay.contains("SPEEDS = {3000, 2000, 1000, 500}"));
        String pause = region(replay, "@Override protected void onPause()", "@Override protected void onStop()");
        assertTrue(pause.contains("stopPlayback()"));
        assertTrue(pause.contains("stopAnalysisForPosition()"));
        String stop = region(replay, "@Override protected void onStop()", "@Override protected void onDestroy()");
        assertTrue(stop.contains("releaseEngine()"));
        String release = region(replay, "private void releaseEngine()", "// ---- Lifecycle");
        assertTrue(release.contains("engineGeneration++"));
        assertTrue(release.contains("analysisToken++"));
        assertTrue(release.contains("((AbstractEngineBridge) engine).shutdown()"));
        String schedule = region(replay, "private void scheduleFollowAnalysis()", "private void runScheduledAnalysis()");
        assertTrue(schedule.contains("!followOn || playing || scrubbing"));
    }

    @Test public void 试走和原谱分离且返回阶段正确() throws IOException {
        String replay = main("app/src/main/java/com/qiyi/board/ReplayActivity.java");
        String enter = region(replay, "private void enterTrialMode()", "private void exitTrialMode()");
        assertTrue(enter.contains("stopPlayback()"));
        assertTrue(enter.contains("trialMode = true"));
        String exit = region(replay, "private void exitTrialMode()", "private void undoLastTrial()");
        assertTrue(exit.contains("cursor.exitTrial()"));
        assertTrue(exit.contains("showPosition(false"));
        assertFalse(replay.contains("moveLog"));
        assertFalse(replay.contains("xiangqi.moveLog"));
    }

    @Test public void 回放重建先恢复原谱进度再校验试走分支() throws IOException {
        String replay = main("app/src/main/java/com/qiyi/board/ReplayActivity.java");
        String open = region(replay, "int savedIndex =", "buildMoveList();");
        assertTrue(open.contains("cursor.seek("));
        assertTrue(open.indexOf("cursor.seek(") < open.indexOf("cursor.restoreTrial("));
        assertTrue(open.contains("state.getByteArray(\"replayTrial\")"));
        String save = region(replay, "protected void onSaveInstanceState(", "private boolean contains(");
        assertTrue(save.contains("if (trialMode) state.putByteArray(\"replayTrial\", cursor.saveTrial())"));
    }

    @Test public void 回放引擎准备时也可停止且已取消请求不会启动() throws IOException {
        String replay = main("app/src/main/java/com/qiyi/board/ReplayActivity.java");
        String button = region(replay, "private boolean analysisActive()", "private void scheduleFollowAnalysis()");
        assertTrue(button.contains("pendingAnalysisAction != null"));
        assertTrue(button.contains("if (analysisActive())"));
        assertTrue(button.contains("stopAnalysisForPosition()"));
        String stop = region(replay, "private void stopAnalysisForPosition()", "private void releaseEngine()");
        assertTrue(stop.contains("pendingAnalysisAction = null"));
        String ready = region(replay, "private void prepareEngine()", "private void startAnalysisLoop(");
        int cancelled = ready.indexOf("if (action == null || !foreground) return;");
        assertTrue(cancelled >= 0 && cancelled < ready.indexOf("action.run()"));
    }

    @Test public void 棋盘位移动画可取消并尊重系统动画设置() throws IOException {
        String view = main("app/src/main/java/com/qiyi/board/view/BoardView.java");
        assertTrue(view.contains("ValueAnimator.areAnimatorsEnabled()"));
        assertTrue(view.contains("public void animateMove("));
        assertTrue(view.contains("public void cancelMoveAnimation()"));
        assertTrue(view.contains("protected void onDetachedFromWindow()"));
        assertFalse(view.contains("canvas.rotate"));
    }
}
