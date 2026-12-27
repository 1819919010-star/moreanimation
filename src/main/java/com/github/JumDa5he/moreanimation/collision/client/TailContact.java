package com.github.JumDa5he.moreanimation.collision.client;

import com.github.JumDa5he.moreanimation.collision.client.ContactBones.Node;
import org.joml.Vector3f;

import java.util.Arrays;

/**
 * 近景或毛刷只补偿接触误差。整条链逐节记录，后续撤销不依赖另一次求解时的角度。
 */
final class TailContact implements AppendageIk.Writer {
    private final Node[] chain;
    private final Node[] edited;
    private final Vector3f[] before;
    private int used;

    TailContact(Node[] chain) {
        this.chain = chain;
        int capacity = Math.min(chain.length, CollisionTailDynamics.MAX_LINKS);
        edited = new Node[capacity];
        before = new Vector3f[capacity];
        Arrays.setAll(before, i -> new Vector3f());
    }

    boolean solve(PoseContactRig rig, AppendageIk solver, Node tip, Vector3f point, Vector3f goal) {
        for (int i = 0; i < edited.length; i++) {
            if (chain[i] == tip) return solver.solve(rig, chain, i + 1, point, goal, 1, this) > 0;
        }
        return false;
    }

    @Override
    public float amplitude(int index, int count, float requested) {
        return Math.min(requested, index == 0 ? .24f : .18f);
    }

    @Override
    public void remember(Node node) {
        edited[used] = node;
        node.pose.rotation(before[used++]);
    }

    void restore() {
        while (used > 0) {
            used--;
            edited[used].pose.rotate(before[used]);
            edited[used] = null;
        }
    }
}
