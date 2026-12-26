package ru.nexora.nukkit;

import cn.nukkit.Player;
import cn.nukkit.network.protocol.types.DisplaySlot;
import cn.nukkit.network.protocol.types.SortOrder;
import cn.nukkit.scoreboard.scoreboard.IScoreboard;
import cn.nukkit.scoreboard.scoreboard.Scoreboard;
import cn.nukkit.scoreboard.scorer.PlayerScorer;
import cn.nukkit.scoreboard.scorer.FakeScorer;
import ru.nexora.players.model.PlayerProfile;
import ru.nexora.players.model.RankDefinition;
import java.util.*;
import java.nio.file.*;
import java.io.*;

/** Main-thread HUD; changes individual lines instead of resending the full scoreboard. */
public final class PlayerHudService {
    private static final String TITLE=VisualTheme.BRAND+" §8│ §6GRIEF";
    private final Map<UUID, IScoreboard> sidebars = new HashMap<>();
    private final Map<UUID, List<String>> rendered = new HashMap<>();
    private final Map<UUID, Long> wallet = new HashMap<>();
    private final Map<UUID, PlayerScorer> tabScorers = new HashMap<>();
    private final IScoreboard tabScoreboard = new Scoreboard("nexora_tab", TITLE, "dummy", SortOrder.DESCENDING);
    private final Properties preferences=new Properties();
    private final Path settings;

    public PlayerHudService(Path settings) throws IOException {
        this.settings=settings;
        if(Files.exists(settings))try(Reader r=Files.newBufferedReader(settings)){preferences.load(r);}
    }
    public boolean toggle(Player p)throws IOException{
        String key=p.getUniqueId().toString();
        boolean enable=preferences.containsKey(key);
        setPreference(key,enable?null:"hidden");
        if(!enable)hideSidebar(p);
        return enable;
    }
    /** The visual style can be disabled independently from the sidebar. */
    public boolean rich(Player p){
        return VisualTheme.packLoaded(p)&&!preferences.containsKey("plain."+p.getUniqueId());
    }
    public boolean toggleStyle(Player p)throws IOException{
        String key="plain."+p.getUniqueId();
        boolean enable=preferences.containsKey(key);
        setPreference(key,enable?null:"plain");
        hideSidebar(p);
        return enable;
    }
    private void setPreference(String key,String value)throws IOException{
        String before=preferences.getProperty(key);
        if(value==null)preferences.remove(key);else preferences.setProperty(key,value);
        Path temp=settings.resolveSibling(settings.getFileName()+".tmp");
        try{
            try(Writer w=Files.newBufferedWriter(temp)){preferences.store(w,"NEXORA visual preferences");}
            try{Files.move(temp,settings,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);}
            catch(AtomicMoveNotSupportedException e){Files.move(temp,settings,StandardCopyOption.REPLACE_EXISTING);}
        }catch(IOException e){if(before==null)preferences.remove(key);else preferences.setProperty(key,before);throw e;}
    }
    public void show(Player player, PlayerProfile profile) {show(player,profile,RankDefinition.get("default"));}
    public void show(Player player, PlayerProfile profile, RankDefinition rank) {update(player,profile,rank);}
    public void update(Player player, PlayerProfile profile) {update(player,profile,RankDefinition.get("default"));}
    public void update(Player p,PlayerProfile profile,RankDefinition rank) {update(p,profile,rank,wallet.getOrDefault(p.getUniqueId(),-1L));}
    public void update(Player p,PlayerProfile profile,RankDefinition rank,long coins){
        UUID id=p.getUniqueId();
        if(coins>=0)wallet.put(id,coins);
        PlayerScorer tab=tabScorers.get(id);
        if(tab==null){
            tab=new PlayerScorer(p);tabScorers.put(id,tab);
            tabScoreboard.addLine(tab,toScore(profile.balance()));
            tabScoreboard.addViewer(p,DisplaySlot.LIST);
        }else if(tabScoreboard.getLine(tab)!=null && tabScoreboard.getLine(tab).getScore()!=toScore(profile.balance())){
            tabScoreboard.getLine(tab).setScore(toScore(profile.balance()));
        }
        if(preferences.containsKey(id.toString()))return;
        List<String> lines=sidebarLines(p,profile,rank,wallet.getOrDefault(id,-1L));
        IScoreboard board=sidebars.get(id);
        List<String> old=rendered.get(id);
        if(board==null||old==null){
            board=new Scoreboard("nexora_profile",VisualTheme.hudIcon(rich(p)&&VisualTheme.compactPackLoaded(p),0)+TITLE,"dummy",SortOrder.DESCENDING);
            for(int i=0;i<lines.size();i++)board.addLine(lines.get(i),lines.size()-i);
            sidebars.put(id,board);board.addViewer(p,DisplaySlot.SIDEBAR);
        }else if(!old.equals(lines)){
            for(int i=0;i<lines.size();i++)if(!old.get(i).equals(lines.get(i))){
                board.removeLine(new FakeScorer(old.get(i)));
                board.addLine(lines.get(i),lines.size()-i);
            }
        }
        rendered.put(id,lines);
    }
    private void hideSidebar(Player p){
        UUID id=p.getUniqueId();IScoreboard board=sidebars.remove(id);rendered.remove(id);
        if(board!=null)board.removeViewer(p,DisplaySlot.SIDEBAR);
    }
    public void hide(Player player){
        UUID id=player.getUniqueId();hideSidebar(player);wallet.remove(id);
        PlayerScorer scorer=tabScorers.remove(id);
        if(scorer!=null){tabScoreboard.removeLine(scorer);tabScoreboard.removeViewer(player,DisplaySlot.LIST);}
    }
    static String compact(long n) {
        if(n<1000)return Long.toString(n);
        if(n<1_000_000)return shortNumber(n,1000,"K");
        if(n<1_000_000_000)return shortNumber(n,1_000_000,"M");
        return shortNumber(n,1_000_000_000,"B");
    }
    private static String shortNumber(long n,long div,String suffix) {
        long a=n/div,b=(n%div)/(div/10);return a+(b==0?"":"."+b)+suffix;
    }
    private List<String> sidebarLines(Player p,PlayerProfile profile,RankDefinition rank,long coins){
        boolean rich=rich(p)&&VisualTheme.compactPackLoaded(p);
        String zone=p.getLevel()==null?"§7Загрузка":VisualTheme.zone(p.getLevel().getFolderName());
        return lines(rich,profile.lastKnownName(),rank,profile.balance(),coins,profile.kills(),profile.deaths(),
                p.getServer().getOnlinePlayers().size(),p.getServer().getMaxPlayers(),p.getPing(),zone);
    }
    static List<String> lines(boolean rich,String name,RankDefinition rank,long money,long coins,long kills,long deaths,
                              int online,int max,int ping,String zone){
        return List.of(
          "§6━━━━━━━━━━━━",VisualTheme.hudIcon(rich,7)+"§f"+name,
          VisualTheme.hudIcon(rich,4)+"§7Ранг: "+rank.color()+rank.displayName(),
          VisualTheme.hudIcon(rich,20)+"§7Зона: "+zone,
          "§5────────────",
          VisualTheme.hudIcon(rich,1)+"§fМонеты §6"+compact(money),
          VisualTheme.hudIcon(rich,2)+"§fNXCoins §d"+(coins<0?"…":compact(coins)),
          "§5──────────── §r",
          VisualTheme.hudIcon(rich,5)+"§fУбийства §a"+compact(kills),
          VisualTheme.hudIcon(rich,22)+"§fСмерти §c"+compact(deaths),
          VisualTheme.hudIcon(rich,7)+"§fОнлайн §a"+online+"§7/"+max,
          VisualTheme.hudIcon(rich,8)+"§fПинг §b"+ping+" §7мс",
          "§6━━━━━━━━━━━━ §r",
          VisualTheme.hudIcon(rich,30)+"§d/menu §8│ §7/quests");
    }
    private int toScore(long value){return (int)Math.min(Integer.MAX_VALUE,value);}
}
