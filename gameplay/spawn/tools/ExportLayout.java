import ru.nexora.gameplay.spawn.HubLayout;
import java.io.*;
public class ExportLayout{
 public static void main(String[] args)throws Exception{
  var h=new HubLayout();
  try(var out=new DataOutputStream(new BufferedOutputStream(new FileOutputStream(args[0])))){
   out.writeInt(HubLayout.R);out.writeInt(HubLayout.MIN_Y);out.writeInt(HubLayout.TOP);
   for(int x=-HubLayout.R;x<=HubLayout.R;x++)for(int z=-HubLayout.R;z<=HubLayout.R;z++)for(int y=HubLayout.MIN_Y;y<=HubLayout.TOP;y++)out.writeShort(h.get(x,y,z));
  }
 }
}
