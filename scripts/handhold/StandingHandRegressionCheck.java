import com.github.JumDa5he.moreanimation.compat.animation.StandingHandRules;
import com.github.JumDa5he.moreanimation.client.StandingHandRenderSpace;
import net.minecraft.world.phys.Vec3;
import org.joml.*;

public class StandingHandRegressionCheck {
    private static void check(boolean value,String message){if(!value)throw new AssertionError(message);}
    public static void main(String[] args)throws Exception {
        check(StandingHandRules.approachSpeed(.4,100)==0,"转向未完成时不可前进");
        check(StandingHandRules.approachSpeed(.01,0)==0,"到位后不能继续向前挤");
        check(StandingHandRules.approachSpeed(.1,0)<StandingHandRules.approachSpeed(.7,0),"接近目标必须减速");
        double distance=.8;int ticks=0;
        while(distance>StandingHandRules.ARRIVAL&&ticks++<200)distance-=StandingHandRules.approachSpeed(distance,0)*.3;
        check(ticks<200&&distance>0,"接近位置必须有限时间收敛，不越过目标后再反向追逐");
        check(!StandingHandRules.settled(.002,0)&&!StandingHandRules.settled(0,12),"移动或未转正不能进入 START");
        check(StandingHandRules.settled(0,0),"站定且朝向正确可以开始");
        check(java.lang.Math.abs(StandingHandRules.turn(179,-179)-181)<.001,"跨越正负180度应走最短方向");
        for(double yaw:new double[]{0,.7,1.57,3.14,-2.6})for(double dx:new double[]{-1,0,1})for(double dz:new double[]{-1,0,1}) {
            double forward=StandingHandRules.forward(dx,dz,yaw),strafe=StandingHandRules.strafe(dx,dz,yaw);
            double x=strafe*java.lang.Math.cos(yaw)-forward*java.lang.Math.sin(yaw);
            double z=forward*java.lang.Math.cos(yaw)+strafe*java.lang.Math.sin(yaw);
            check(java.lang.Math.abs(x-dx)<1e-9&&java.lang.Math.abs(z-dz)<1e-9,"面对玩家时侧移/倒退也应走向目标，不可交换方向");
        }
        for(double attribute:new double[]{.1,.3,.6}) {
            double remaining=1,velocity=0;int steps=0;
            while(remaining>StandingHandRules.ARRIVAL&&steps++<200) {
                velocity+=StandingHandRules.inputSpeed(remaining,attribute);
                remaining-=velocity;velocity*=.546;
            }
            check(steps<200&&remaining>=0,"包含地面惯性时不同移速都应到位且不越过目标");
        }
        var viewField=StandingHandRenderSpace.class.getDeclaredField("VIEW");viewField.setAccessible(true);
        var invField=StandingHandRenderSpace.class.getDeclaredField("INVERSE");invField.setAccessible(true);
        var cameraField=StandingHandRenderSpace.class.getDeclaredField("camera");cameraField.setAccessible(true);
        Matrix4f view=(Matrix4f)viewField.get(null),inverse=(Matrix4f)invField.get(null);
        Vec3 camera=new Vec3(138,75,-80),world=new Vec3(140.1,76.2,-78.6);cameraField.set(null,camera);
        int samples=0;
        for(float yaw:new float[]{0,45,90,179,-125})for(float pitch:new float[]{-60,0,37,85}) {
            view.identity().rotateZ(.15f).rotateX((float)java.lang.Math.toRadians(pitch)).rotateY((float)java.lang.Math.toRadians(yaw+180));
            inverse.set(view).invert();
            Vector3f rendered=view.transformPosition(new Vector3f((float)(world.x-camera.x),(float)(world.y-camera.y),(float)(world.z-camera.z)));
            check(StandingHandRenderSpace.world(rendered).distanceTo(world)<.00001,"不同观察角度应还原同一个掌心世界坐标");
            check(StandingHandRenderSpace.rendered(world).distance(rendered)<.00001,"求解目标应转换回当前渲染空间");samples++;
        }
        System.out.println("PASS: arrival/braking/settling and "+samples+" camera rotation round trips; approach ticks="+ticks);
    }
}
