//! 选词期间固定当前候选。更新到下一帧后，上一帧的触点失效。

package app.qingjian.inputmethod.candidates

internal class CandidatePress {
    private var locked = false
    var index = -1
        private set
    var stale = false
        private set

    fun allowPrediction(panelOpen: Boolean) = !panelOpen && !locked

    fun begin(candidate: Int, protect: Boolean) {
        index = candidate
        stale = false
        if (protect) locked = true
    }

    fun nextFrame() {
        locked = false
        index = -1
        stale = true
    }
}
