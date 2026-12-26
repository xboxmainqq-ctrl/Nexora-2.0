package ru.nexora.players.storage;

import ru.nexora.players.model.RankDefinition;
import java.util.*;
import static ru.nexora.players.storage.GameplayRepository.CaseType;

/** Server-owned case odds and UI labels share one immutable catalog. 10,000 points = 100%. */
public final class CaseCatalog {
 public static final int SCALE=10000;
 public static final int RANK_DAYS=7;
 public enum Kind { MONEY,NXCOINS,RANK }
 public record Prize(Kind kind,long amount,String rank,int points,long fallback){
  public Prize{
   Objects.requireNonNull(kind);
   if(points<=0||points>SCALE)throw new IllegalArgumentException("Invalid case weight");
   if(kind==Kind.RANK){
    if(rank==null||!RankDefinition.exists(rank)||RankDefinition.get(rank).administrative()||"default".equals(rank)||amount!=0||fallback<=0)throw new IllegalArgumentException("Invalid donor rank");
   }else if(rank!=null||amount<=0||fallback!=0)throw new IllegalArgumentException("Invalid currency reward");
  }
  public String chance(){
   String v=String.format(Locale.ROOT,"%.2f",points/100.0);
   return v.replaceFirst("\\.00$","").replaceFirst("(\\.[0-9])0$","$1").replace('.',',')+"%";
  }
  public String title(){
   return switch(kind){
    case MONEY->grouped(amount)+" монет";
    case NXCOINS->grouped(amount)+" NXCoins";
    case RANK->RankDefinition.get(rank).displayName()+" на "+RANK_DAYS+" дн.";
   };
  }
 }
 public static String grouped(long n){return String.format(Locale.ROOT,"%,d",n).replace(',',' ');}
 private static Prize money(long v,int weight){return new Prize(Kind.MONEY,v,null,weight,0);}
 private static Prize coins(long v,int weight){return new Prize(Kind.NXCOINS,v,null,weight,0);}
 private static Prize rank(String v,int weight,long fallback){return new Prize(Kind.RANK,0,v,weight,fallback);}
 // Legacy API/history remain available for compatibility, but are not part of the 0.6 player-facing crate menu.
 private static final List<Prize> CLASSIC=List.of(money(100,5000),coins(15,2500),money(300,1500),rank("vip",700,30),rank("premium",200,30),rank("hero",100,30));
 private static final List<Prize> TREASURY=List.of(
  money(5000,6500),money(10000,2000),money(25000,900),money(50000,300),money(100000,150),money(250000,100),money(500000,40),money(1000000,10));
 private static final List<Prize> NXCOINS=List.of(coins(100,4800),coins(150,2500),coins(250,1500),coins(500,800),coins(750,300),coins(1000,100));
 private static final List<Prize> PRIVILEGE=List.of(
  rank("vip",3500,100),rank("premium",2300,150),rank("hero",1600,200),rank("elite",1000,250),rank("overlord",620,350),
  rank("legend",400,450),rank("phantom",250,600),rank("titan",170,700),rank("divine",100,850),rank("nexus",60,1000));
 private static final List<CaseType> CURRENT=List.of(CaseType.PRIVILEGE,CaseType.TREASURY,CaseType.NXCOINS);
 static{
  Set<String> expected=new HashSet<>();
  RankDefinition.all().forEach((key,value)->{if(!key.equals("default")&&!value.administrative())expected.add(key);});
  Set<String> actual=new HashSet<>();
  int previous=SCALE+1;
  for(Prize p:PRIVILEGE){
   if(!actual.add(p.rank())||p.points()>=previous)throw new IllegalStateException("Duplicate donor rank or non-decreasing odds");
   previous=p.points();
  }
  if(!actual.equals(expected))throw new IllegalStateException("Donor case must include exactly all purchasable privileges");
  for(CaseType type:CaseType.values())if(prizes(type).stream().mapToInt(Prize::points).sum()!=SCALE)throw new IllegalStateException("Odds must sum to 100% for "+type);
 }
 private CaseCatalog(){}
 public static List<CaseType> current(){return CURRENT;}
 public static List<Prize> prizes(CaseType type){return switch(type){case CLASSIC->CLASSIC;case TREASURY->TREASURY;case NXCOINS->NXCOINS;case PRIVILEGE->PRIVILEGE;};}
 public static int donorOrder(String rank){
  if("default".equals(rank))return 0;
  for(int i=0;i<PRIVILEGE.size();i++)if(Objects.equals(PRIVILEGE.get(i).rank(),rank))return i+1;
  return -1;
 }
 public static Prize choose(CaseType type,int roll){
  if(roll<0||roll>=SCALE)throw new IllegalArgumentException("Invalid case roll");
  int edge=0;
  for(Prize p:prizes(type)){edge+=p.points();if(roll<edge)return p;}
  throw new IllegalStateException("Incomplete case catalog");
 }
}
