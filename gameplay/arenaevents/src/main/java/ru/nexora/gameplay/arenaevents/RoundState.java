package ru.nexora.gameplay.arenaevents;

import java.util.*;

/** Main-thread single-round rules, independent of the Nukkit adapter. */
final class RoundState {
    enum Mode {
        CAPTURE("Захват кристалла",399,180,1),
        MYSTIC("Мистический сундук",130,140,1);
        final String title;final int icon,money,keys;
        Mode(String title,int icon,int money,int keys){this.title=title;this.icon=icon;this.money=money;this.keys=keys;}
    }
    enum Phase { LOBBY,ACTIVE,FINISHED }
    record Member(UUID id,String name,int slot,int score){}
    record Outcome(UUID winner,String name,String reason,boolean solo){}
    final UUID id=UUID.randomUUID();
    final Mode mode;
    final int minimum,maximum,goal;
    private final long durationMs;
    private final Map<UUID,Member> members=new LinkedHashMap<>();
    private Phase phase=Phase.LOBBY;
    private long deadline,nextPoint;
    private int serial;
    RoundState(Mode mode,long now,int lobbySec,int roundSec,int goal,int minimum,int maximum){
        this.mode=Objects.requireNonNull(mode);
        this.deadline=now+lobbySec*1000L;this.durationMs=roundSec*1000L;this.goal=goal;this.minimum=minimum;this.maximum=maximum;
    }
    Phase phase(){return phase;}
    long remaining(long now){return Math.max(0,(deadline-now+999)/1000);}
    boolean due(long now){return now>=deadline;}
    int size(){return members.size();}
    Member get(UUID player){return members.get(player);}
    List<Member> members(){return List.copyOf(members.values());}
    List<Member> leaders(){return members.values().stream().sorted(Comparator.comparingInt(Member::score).reversed().thenComparing(Member::name)).toList();}
    Member enroll(UUID player,String name,long now){
        if(phase!=Phase.LOBBY||due(now)||members.size()>=maximum||members.containsKey(player))return null;
        Member m=new Member(player,name,serial++,0);members.put(player,m);return m;
    }
    void remove(UUID player){members.remove(player);}
    boolean activate(long now){
        if(phase!=Phase.LOBBY||!due(now)||members.size()<minimum)return false;
        phase=Phase.ACTIVE;deadline=now+durationMs;nextPoint=now+1000;return true;
    }
    Outcome tick(long now,Set<UUID> touching){
        if(phase!=Phase.ACTIVE)return null;
        if(size()<minimum)return close(null,"Недостаточно участников");
        if(due(now)){
            if(mode==Mode.CAPTURE){
                List<Member> sorted=leaders();
                if(!sorted.isEmpty()&&sorted.getFirst().score()>=Math.min(5,goal)&&
                    (sorted.size()==1||sorted.getFirst().score()>sorted.get(1).score()))return close(sorted.getFirst(),"Время вышло");
            }
            return close(null,"Время вышло — победителя нет");
        }
        if(mode!=Mode.CAPTURE||now<nextPoint)return null;
        nextPoint=now+1000;
        List<UUID> contenders=touching.stream().filter(members::containsKey).distinct().toList();
        if(contenders.size()!=1)return null;
        Member m=members.get(contenders.getFirst());
        m=new Member(m.id(),m.name(),m.slot(),m.score()+1);members.put(m.id(),m);
        return m.score()>=goal?close(m,"Кристалл захвачен"):null;
    }
    Outcome claim(UUID player,long now){
        if(phase!=Phase.ACTIVE||mode!=Mode.MYSTIC||due(now)||size()<minimum)return null;
        Member m=members.get(player);return m==null?null:close(m,"Мистический сундук найден");
    }
    Outcome cancel(String reason){return phase==Phase.FINISHED?null:close(null,reason);}
    private Outcome close(Member winner,String reason){
        phase=Phase.FINISHED;
        return new Outcome(winner==null?null:winner.id(),winner==null?null:winner.name(),reason,mode==Mode.MYSTIC&&size()==1);
    }
}
