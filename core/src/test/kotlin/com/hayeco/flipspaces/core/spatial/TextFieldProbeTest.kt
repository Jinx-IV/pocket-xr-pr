package com.hayeco.flipspaces.core.spatial

import com.hayeco.flipspaces.core.spatial.TextFieldProbe.Answer
import org.junit.Assert.assertEquals
import org.junit.Test

/** Entries as a Galaxy Z Flip 7 on Android 17 wrote them on 23 Dec 2026, Chrome in a window on display 45. */
class TextFieldProbeTest {
    private fun dump(requests: String = "", started: String = "", shown: String = "") = """
Input Method Manager Service state:
    mUserDataRepository:
      curEditorInfo:
        inputType=0x208001 imeOptions=0x12000004 privateImeOptions=null
    mStartInputHistory:
$started
    mSoftInputShowHideHistory:
$shown
  mImeTrackerService#History:
    mActiveEntries: 0 elements
    mCompletedEntries: 200 elements
$requests
  UserId=0
    mCurClient=ClientState{e1c952c mUid=10591 mPid=29934 mSelfReportedDisplayId=45}
"""

    private fun request(time: Long, type: String = "TYPE_SHOW", reason: String = "SHOW_SOFT_INPUT", display: Int = 45) = """
      #4792 $type - STATUS_FAIL - com.android.chrome:5bb2ff9a (3ms):
        startTime=2026-12-23 14:46:24.203 (timestamp=$time) ORIGIN_CLIENT
        reason=$reason PHASE_SERVER_UPDATE_CLIENT_VISIBILITY
        userId=0 displayId=$display
        requestWindowName=not set"""

    private fun start(time: Long, reason: String, type: String = "0x22c0a1", display: Int = 45) = """
      StartInput #1190:
        time=2026-12-23 14:47:08.719 (timestamp=$time) reason=$reason restarting=false
        imeToken=android.os.Binder@b4399bf [org.futo.inputmethod.latin/.LatinIME] imeUserId=0 imeDisplayId=0
        targetWin=android.os.BinderProxy@f480d7 [com.android.chrome] targetUserId=0 targetDisplayId=$display clientBindSeq=1613
        softInputMode=STATE_UNSPECIFIED|ADJUST_RESIZE
        inputType=$type imeOptions=0x12000001 fieldId=0xffffffff fieldName=null actionId=0 actionLabel=null"""

    private fun read(dump: String) = TextFieldProbe.read(dump, 45, sinceUptimeMs = 1_000, sinceElapsedMs = 5_000)

    @Test fun `an app's request since the tap wants the keyboard, whatever came of it`() {
        assertEquals(Answer.WANTED, read(dump(requests = request(5_100))))
        assertEquals(Answer.WANTED, read(dump(requests = request(5_100) + request(5_200, "TYPE_HIDE", "HIDE_DISPLAY_IME_POLICY_HIDE"))))
    }

    @Test fun `an older request, another display's, a hide or Android's own move of it do not`() {
        assertEquals(Answer.NOT_WANTED, read(dump(requests = request(4_900))))
        assertEquals(Answer.NOT_WANTED, read(dump(requests = request(5_100, display = 0))))
        assertEquals(Answer.NOT_WANTED, read(dump(requests = request(5_100, "TYPE_HIDE", "HIDE_SOFT_INPUT"))))
        assertEquals(Answer.NOT_WANTED, read(dump(requests = request(5_100, reason = "SHOW_INPUT_TARGET_CHANGED"))))
    }

    @Test fun `another field given to the keyboard counts, the same one with its window's focus back does not`() {
        assertEquals(Answer.WANTED, read(dump(started = start(1_100, "VIEW_CHANGED"))))
        assertEquals(Answer.WANTED, read(dump(started = start(1_100, "APP_CALLED_RESTART_INPUT_API"))))
        assertEquals(Answer.NOT_WANTED, read(dump(started = start(1_100, "WINDOW_FOCUS_GAIN"))))
        assertEquals(Answer.NOT_WANTED, read(dump(started = start(1_100, "ACTIVATED_BY_IMMS"))))
        assertEquals(Answer.NOT_WANTED, read(dump(started = start(1_100, "VIEW_CHANGED", type = "0x0"))))
        assertEquals(Answer.NOT_WANTED, read(dump(started = start(900, "VIEW_CHANGED"))))
        assertEquals(Answer.NOT_WANTED, read(dump(started = start(1_100, "VIEW_CHANGED", display = 44))))
    }

    @Test fun `an Android whose requests carry no display is read from the ones acted on`() {
        val shown = """
      SoftInputShowHide[0] #291:
        time=2026-12-23 14:46:24.229 (timestamp=1100)
        reason=SHOW_SOFT_INPUT inFullscreenMode=false
        requestClient=ClientState{30b57b8 mUid=10279 mPid=31103 mSelfReportedDisplayId=45}
        editorInfo: inputType=2277537 privateImeOptions=null fieldId (viewId)=-1"""
        assertEquals(Answer.WANTED, read(dump(shown = shown)))
    }

    @Test fun `a dump with none of the lists can't tell, an error is no answer`() {
        assertEquals(Answer.UNREADABLE, read("Input Method Manager Service state:\n  mCurClient=null"))
        assertEquals(null, Answer.of("the panel service is not connected"))
        assertEquals(Answer.WANTED, Answer.of("WANTED"))
    }
}
