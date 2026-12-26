package ru.nexora.gameplay.admin;

import java.io.*;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

/** Atomic, bounded moderation state and audit journal. Player-facing sanctions are UUID-scoped. */
final class ModerationStore {
    record Active(long until,String reason){}
    record Entry(long sequence,String action,UUID target,String name,String actor,long at,long until,String reason){}
    private final Path file;
    private Properties data=new Properties();
    private static final int LIMIT=10_000;

    ModerationStore(Path file,Path legacyMutes)throws IOException {
        this.file=file;
        if(Files.exists(file)){
            data=load(file);validate(data);return;
        }
        // Import once, never change the legacy file. It remains a rollback reference.
        if(Files.exists(legacyMutes)){
            Properties old=load(legacyMutes);
            Properties imported=new Properties();
            for(String key:old.stringPropertyNames()){
                try{
                    UUID id=UUID.fromString(key);long until=Long.parseLong(old.getProperty(key));
                    if(until>0) imported.setProperty("mute."+id,encodeActive(new Active(until,"Импорт прежнего ограничения")));
                }catch(RuntimeException e){throw new IOException("Malformed legacy mute: "+key,e);}
            }
            commit(imported);
        }
    }

    private static Properties load(Path file)throws IOException{
        Properties p=new Properties();
        try(InputStream in=Files.newInputStream(file)){p.load(in);}
        return p;
    }
    private static String text(String s){return Base64.getUrlEncoder().withoutPadding().encodeToString(s.getBytes(StandardCharsets.UTF_8));}
    private static String decode(String s){return new String(Base64.getUrlDecoder().decode(s),StandardCharsets.UTF_8);}
    private static String encodeActive(Active a){return a.until()+":"+text(a.reason());}
    private static Active decodeActive(String s){String[] a=s.split(":",-1);if(a.length!=2)throw new IllegalArgumentException();return new Active(Long.parseLong(a[0]),decode(a[1]));}
    private static String encodeEntry(Entry e){
        return String.join(":",e.action(),e.target().toString(),text(e.name()),text(e.actor()),Long.toString(e.at()),Long.toString(e.until()),text(e.reason()));
    }
    private static Entry decodeEntry(long seq,String s){
        String[] a=s.split(":",-1);
        if(a.length!=7)throw new IllegalArgumentException();
        return new Entry(seq,a[0],UUID.fromString(a[1]),decode(a[2]),decode(a[3]),Long.parseLong(a[4]),Long.parseLong(a[5]),decode(a[6]));
    }
    private static void validate(Properties p)throws IOException{
        try{
            long seq=Long.parseLong(p.getProperty("sequence","0"));if(seq<0)throw new IllegalArgumentException();
            for(String k:p.stringPropertyNames()){
                if(k.equals("sequence"))continue;
                if(k.startsWith("mute.")||k.startsWith("ban.")){
                    UUID.fromString(k.substring(k.indexOf('.')+1));
                    if(decodeActive(p.getProperty(k)).until()<=0)throw new IllegalArgumentException();
                }else if(k.startsWith("history.")){
                    long n=Long.parseLong(k.substring(8));if(n<=0||n>seq)throw new IllegalArgumentException();
                    decodeEntry(n,p.getProperty(k));
                }else throw new IllegalArgumentException();
            }
        }catch(RuntimeException e){throw new IOException("Moderation data is malformed",e);}
    }

    Active active(String type,UUID target,long now){
        String raw=data.getProperty(type+"."+target);
        if(raw==null)return null;
        Active a=decodeActive(raw);return a.until()>now?a:null;
    }

    /** Active state and its audit entry commit together. No new state on failure. */
    void record(String action,UUID target,String name,String actor,long now,long until,String reason)throws IOException{
        if(!Set.of("mute","unmute","tempban","unban","kick").contains(action))throw new IllegalArgumentException("Invalid action");
        Properties next=new Properties();next.putAll(data);
        switch(action){
            case "mute","tempban" -> {
                if(until<=now)throw new IllegalArgumentException("Expiry already passed");
                next.setProperty((action.equals("mute")?"mute.":"ban.")+target,encodeActive(new Active(until,reason)));
            }
            case "unmute","unban" -> next.remove((action.equals("unmute")?"mute.":"ban.")+target);
            case "kick" -> {if(until!=0)throw new IllegalArgumentException("Kick is immediate");}
        }
        long seq=Math.addExact(Long.parseLong(next.getProperty("sequence","0")),1);
        Entry e=new Entry(seq,action,target,name,actor,now,until,reason);
        next.setProperty("sequence",Long.toString(seq));
        next.setProperty("history."+seq,encodeEntry(e));
        next.remove("history."+(seq-LIMIT));
        commit(next);
    }
    List<Entry> history(String filter,int page,int size){
        if(page<1||page>1000||size<1||size>50)throw new IllegalArgumentException();
        return data.stringPropertyNames().stream()
                .filter(key->key.startsWith("history."))
                .map(key->decodeEntry(Long.parseLong(key.substring(8)),data.getProperty(key)))
                .filter(e->filter==null||e.name().equalsIgnoreCase(filter)||e.target().toString().equalsIgnoreCase(filter))
                .sorted(Comparator.comparingLong(Entry::sequence).reversed()).skip((long)(page-1)*size).limit(size).toList();
    }

    void purge(long now)throws IOException {
        Properties next=new Properties();next.putAll(data);
        boolean changed=false;
        for(String k:data.stringPropertyNames())if(k.startsWith("mute.")||k.startsWith("ban.")){
            if(decodeActive(data.getProperty(k)).until()<=now){next.remove(k);changed=true;}
        }
        if(changed)commit(next);
    }
    private void commit(Properties next)throws IOException {
        Files.createDirectories(file.getParent());Path tmp=Files.createTempFile(file.getParent(),"moderation-",".tmp");
        try{
            try(OutputStream out=Files.newOutputStream(tmp)){next.store(out,"NEXORA moderation state and audit journal");}
            try(FileChannel channel=FileChannel.open(tmp,StandardOpenOption.WRITE)){channel.force(true);}
            Files.move(tmp,file,StandardCopyOption.REPLACE_EXISTING,StandardCopyOption.ATOMIC_MOVE);
            data=next;
        }finally{Files.deleteIfExists(tmp);}
    }
}
