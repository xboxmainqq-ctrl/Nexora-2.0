package ru.nexora.gameplay.spawn;
import java.io.*;
public class ExportVillage {
    public static void main(String[] args)throws Exception{
        var v=new VillageLayout(new HubLayout());
        try(var out=new DataOutputStream(new BufferedOutputStream(new FileOutputStream(args[0])))){
            out.writeInt(HubLayout.R);out.writeInt(HubLayout.MIN_Y);out.writeInt(HubLayout.TOP);
            out.writeInt(v.count());out.writeInt(v.groups());
            for(int x=-HubLayout.R;x<=HubLayout.R;x++)for(int z=-HubLayout.R;z<=HubLayout.R;z++)for(int y=HubLayout.MIN_Y;y<=HubLayout.TOP;y++){
                var p=new HubDecoration.Point(x,y,z);
                var a=v.plan.get(p);
                out.writeShort(a==null?v.source(p):a.material().id()<<4|a.material().data());
            }
        }
    }
}
