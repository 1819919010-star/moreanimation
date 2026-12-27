import com.github.JumDa5he.moreanimation.client.ChannelPolicy.Role;
import com.github.JumDa5he.moreanimation.client.ChannelPolicy;

public final class ChannelPolicyCheck {
    public static void main(String[] args) {
        int count = 0;
        for (Role role : Role.values())
            for (int written = 0; written < 8; written++)
                for (int pose = 0; pose < 8; pose++)
                    for (int body = 0; body < 8; body++)
                        for (int face = 0; face < 8; face++)
                            for (int exclude = 0; exclude < 8; exclude++) {
                                int mask = ChannelPolicy.blocked(role, written, pose, body, face, exclude);
                                if ((mask & ~written) != 0) throw new AssertionError("空轨道被接管");
                                for (int bit = 1; bit <= 4; bit *= 2) {
                                    boolean conflict = (exclude & bit) != 0
                                            || (pose & bit) != 0 && role != Role.BODY
                                            || (body & bit) != 0 && role != Role.BODY
                                            || (face & bit) != 0 && (pose & bit) == 0 && role != Role.FACE;
                                    if (((mask & bit) != 0) != (conflict && (written & bit) != 0)) {
                                        throw new AssertionError(role + " 冲突通道裁决不符");
                                    }
                                }
                                int keyed = ChannelPolicy.keyed(role, written, pose, body, face, exclude);
                                int allowed = switch (role) {
                                    case BODY -> body;
                                    case FACE -> face & ~(pose | body);
                                    default -> ~(pose | body | face);
                                };
                                if ((written & ~keyed) != (written & allowed & ~exclude))
                                    throw new AssertionError(role + " 缺帧继承错误");
                                count++;
                            }
        System.out.println("通过 " + count + " 组通道组合");
    }
}
