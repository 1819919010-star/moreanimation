package com.github.JumDa5he.moreanimation.collision.client;

/** 把两个游戏刻之间到达的短按、松开、再按依次交还给原版。每次拎持独立计数。 */
public final class GripJumpInput {
    private boolean sampled, emitted;
    private int remaining;

    public void edge(boolean down) {
        if (down == sampled) return;
        sampled = down;
        // 只缓存一组双击。严重卡帧时丢掉最老的一对，不拖延松键。
        if (++remaining > 4) remaining -= 2;
    }

    public boolean next(boolean down) {
        edge(down);
        if (remaining != 0) {
            remaining--;
            emitted = !emitted;
        }
        return emitted;
    }
}
