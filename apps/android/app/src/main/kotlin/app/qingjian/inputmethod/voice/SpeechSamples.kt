//! 解码线程暂存采集到的短整型帧。送模型时只转换一次，不给短句预分配整段录音。

package app.qingjian.inputmethod.voice

internal class SpeechSamples {
    private val frames = ArrayList<ShortArray>(4)
    var size = 0
        private set

    fun add(frame: ShortArray) {
        frames.add(frame)
        size += frame.size
    }

    fun drain(reuse: FloatArray? = null): FloatArray {
        val output = if (reuse?.size == size) reuse else FloatArray(size)
        var index = 0
        for (frame in frames) {
            for (sample in frame) output[index++] = sample / 32768f
        }
        frames.clear()
        size = 0
        return output
    }
}
