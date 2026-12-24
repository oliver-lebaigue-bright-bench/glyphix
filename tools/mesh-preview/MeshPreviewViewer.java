import com.glyphix.app.logic.mesh.*;
import java.io.Console;
import java.util.Arrays;

/** Terminal companion for an explicitly paired development session. No audio or hardware access. */
public class MeshPreviewViewer {
    public static void main(String[] args)throws Exception{
        Console console=System.console();if(console==null)throw new IllegalStateException("Run in an interactive terminal for private code entry");
        char[] privateCode=console.readPassword("Enter private pairing code: ");if(privateCode==null)return;
        try(MeshViewerController controller=new MeshViewerController()){
            boolean accepted;try{accepted=controller.start(new String(privateCode));}finally{Arrays.fill(privateCode,'\0');}
            if(!accepted){System.out.println("Invalid pairing invitation.");return;}
            MeshViewerController.State last=null;
            while(true){
                MeshViewerController.State state=controller.state();if(state!=last){System.out.println(state);last=state;}
                if(state==MeshViewerController.State.ERROR||state==MeshViewerController.State.DISCONNECTED)break;
                if(state==MeshViewerController.State.CONNECTED){float[] bands=controller.preview();StringBuilder line=new StringBuilder();for(float value:bands){line.append('[');for(int i=0;i<8;i++)line.append(i<Math.round(value*8)?'#':'.');line.append(']');}System.out.println(line);}
                Thread.sleep(500);
            }
        }
    }
}
