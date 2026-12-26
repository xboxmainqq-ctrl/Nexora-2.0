package ru.nexora.gameplay.arenaevents;
import java.nio.file.*;
import java.io.*;
import java.util.*;
import java.nio.charset.StandardCharsets;

final class ReturnStore {
    record Point(String world,double x,double y,double z,float yaw,float pitch){
        Point{
            if(world==null||world.isBlank()||world.length()>256||world.equals(ArenaWorld.WORLD)||
                !Double.isFinite(x)||!Double.isFinite(y)||!Double.isFinite(z)||
                Math.abs(x)>30000000||Math.abs(z)>30000000||y<-2048||y>4096||
                !Float.isFinite(yaw)||!Float.isFinite(pitch))throw new IllegalArgumentException("Invalid return point");
        }
    }
    private final Path path;
    private final Map<UUID,Point> points=new HashMap<>();
    ReturnStore(Path path)throws IOException{
        this.path=path;
        if(!Files.exists(path))return;
        Properties p=new Properties();
        try(Reader in=Files.newBufferedReader(path)){p.load(in);}
        try{
            for(String key:p.stringPropertyNames()){
                String[] a=p.getProperty(key).split(",",-1);if(a.length!=6)throw new IllegalArgumentException("Invalid return record");
                Point pos=new Point(new String(Base64.getUrlDecoder().decode(a[0]),StandardCharsets.UTF_8),
                    Double.parseDouble(a[1]),Double.parseDouble(a[2]),Double.parseDouble(a[3]),Float.parseFloat(a[4]),Float.parseFloat(a[5]));
                points.put(UUID.fromString(key),pos);
            }
        }catch(RuntimeException e){throw new IOException("Arena return file invalid; left unchanged",e);}
    }
    Point get(UUID id){return points.get(id);}
    void remember(UUID id,Point pos)throws IOException{
        Point old=points.put(id,pos);try{save();}catch(IOException e){if(old==null)points.remove(id);else points.put(id,old);throw e;}
    }
    void forget(UUID id)throws IOException{
        Point old=points.remove(id);if(old==null)return;
        try{save();}catch(IOException e){points.put(id,old);throw e;}
    }
    private void save()throws IOException{
        Properties p=new Properties();points.forEach((id,pos)->p.setProperty(id.toString(),String.join(",",
            Base64.getUrlEncoder().withoutPadding().encodeToString(pos.world().getBytes(StandardCharsets.UTF_8)),
            Double.toString(pos.x()),Double.toString(pos.y()),Double.toString(pos.z()),Float.toString(pos.yaw()),Float.toString(pos.pitch()))));
        Files.createDirectories(path.getParent());Path tmp=path.resolveSibling(path.getFileName()+".tmp");
        try(Writer w=Files.newBufferedWriter(tmp)){p.store(w,"NEXORA arena return destinations");}
        try{Files.move(tmp,path,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);}
        catch(AtomicMoveNotSupportedException ignored){Files.move(tmp,path,StandardCopyOption.REPLACE_EXISTING);}
    }
}
