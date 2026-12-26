package ru.nexora.gameplay.survival;

import java.util.*;

final class HomeSlots {
    static boolean valid(String name){return name!=null&&name.matches("[a-z0-9_]{1,16}")&&!name.equals("list");}
    static String key(UUID id,String name){return id+".home"+(name.equals("home")?"":"."+name);}
    static List<String> names(Properties data,UUID id){
        List<String> result=new ArrayList<>();String legacy=key(id,"home"),prefix=legacy+".";
        if(data.containsKey(legacy))result.add("home");
        data.stringPropertyNames().stream().filter(k->k.startsWith(prefix)).map(k->k.substring(prefix.length()))
                .filter(n->valid(n)&&!n.equals("home")).sorted().forEach(result::add);
        return List.copyOf(result);
    }
    static boolean usable(List<String> names,String name,int limit){int index=names.indexOf(name);return index>=0&&index<limit;}
}
