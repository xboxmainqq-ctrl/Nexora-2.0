package smoke;
import cn.nukkit.*;
import cn.nukkit.plugin.PluginBase;
import cn.nukkit.network.SourceInterface;
import cn.nukkit.network.session.NetworkPlayerSession;
import cn.nukkit.network.protocol.*;
import cn.nukkit.network.protocol.types.inventory.*;
import cn.nukkit.network.protocol.types.inventory.itemstack.request.*;
import cn.nukkit.network.protocol.types.inventory.itemstack.request.action.*;
import cn.nukkit.event.server.DataPacketReceiveEvent;
import cn.nukkit.event.player.PlayerFormRespondedEvent;
import cn.nukkit.form.window.FormWindowSimple;
import cn.nukkit.inventory.*;
import cn.nukkit.item.Item;
import cn.nukkit.utils.BinaryStream;
import ru.nexora.gameplay.ui.ChestUI;
import java.net.InetSocketAddress;
import java.util.*;

public final class UiTransitionSmoke extends PluginBase {
 private static final SourceInterface STUB=new SourceInterface(){
  public NetworkPlayerSession getSession(InetSocketAddress a){return null;}
  public int getNetworkLatency(Player p){return 0;}
  public void close(Player p){}public void close(Player p,String r){}public void setName(String name){}
  public boolean process(){return true;}public void shutdown(){}public void emergencyShutdown(){}
 };
 static final class Fake extends Player {
  final UUID uuid=UUID.randomUUID();final List<DataPacket> packets=new ArrayList<>();final List<String> messages=new ArrayList<>();
  FormWindowSimple lastForm;boolean fakeIdle;
  Fake(){super(STUB,1L,new InetSocketAddress("127.0.0.1",19999));
   this.protocol=GameVersion.V1_26_60.getProtocol();this.gameVersion=GameVersion.V1_26_60;this.spawned=true;
   this.inventory=new PlayerInventory(this);this.offhandInventory=new PlayerOffhandInventory(this);this.addDefaultWindows();
   this.setLevel(getServer().getLevelByName("nexora_hub"));this.x=0.5;this.y=71;this.z=15.5;
   for(int x=-1;x<=1;x++)for(int z=-1;z<=1;z++)getLevel().loadChunk(x,z,true);
  }
  @Override public UUID getUniqueId(){return uuid;}
  @Override public String getName(){return "UiTransitionSmoke";}
  @Override public boolean isAlive(){return true;}
  @Override public boolean isOnline(){return true;}
  @Override public boolean dataPacket(DataPacket p){packets.add(p);return true;}
  @Override public void sendMessage(String msg){messages.add(msg);}
  @Override public Optional<Inventory> getTopWindow(){return fakeIdle?Optional.of(getCraftingGrid()):super.getTopWindow();}
  @Override public int showFormWindow(cn.nukkit.form.window.FormWindow w){if(w instanceof FormWindowSimple simple)lastForm=simple;return super.showFormWindow(w);}
  void clientClose(Inventory i){this.closingWindowId=getWindowId(i);removeWindow(i,true);this.closingWindowId=Integer.MIN_VALUE;}
 }
 private Fake player; private ChestUI ui;private int selections;
 private void require(boolean v,String msg){if(!v)throw new IllegalStateException(msg);}
 private void check(Runnable r){try{r.run();}catch(Throwable e){getLogger().error("UI08_SMOKE_FAIL",e);}}
 private void later(int ticks,Runnable r){getServer().getScheduler().scheduleDelayedTask(this,()->check(r),ticks);}
 private Inventory menu(){
  var inv=player.getTopWindow().orElseThrow();
  require(inv.getType()==InventoryType.DOUBLE_CHEST&&player.getWindowId(inv)>=0,"menu not opened; "+player.messages);
  require(inv.getSize()==54,"wrong inventory size");return inv;
 }
 private void open(String title){ui.open(player,title,List.of(
    new ChestUI.Button(38,276,"PAGE LINK",q->{selections++;ui.open(q,"SECOND PAGE",List.of(new ChestUI.Button(38,264,"SECOND LINK",v->{selections++;v.sendMessage("success");})));})));
    require(ui.hasOpenOrPending(player),"pending menu missing; "+player.messages);
 }
 private DataPacketReceiveEvent packet(DataPacket p){var event=new DataPacketReceiveEvent(player,p);ui.packet(event);return event;}
 private ItemStackRequestPacket tap(Inventory inv,int slot,int netId,int req){
  ItemStackRequestPacket packet=new ItemStackRequestPacket();
  packet.getRequests().add(new ItemStackRequest(req,new ItemStackRequestAction[]{new TakeAction(1,
    new ItemStackRequestSlotData(ContainerSlotType.LEVEL_ENTITY,slot,netId,null),
    new ItemStackRequestSlotData(ContainerSlotType.CURSOR,0,0,null))},new String[0]));
  return packet;
 }
 @Override public void onEnable(){later(20,()->{
   ui=(ChestUI)getServer().getPluginManager().getPlugin("NEXORA_UI");player=new Fake();open("PAGE ONE");later(15,this::inPlace);
 });}
 private void inPlace(){
  Inventory inv=menu();int window=player.getWindowId(inv),oldNet=inv.getItem(38).getStackNetId();int start=player.packets.size();
  player.fakeIdle=true;
  require(packet(tap(inv,38,oldNet,100)).isCancelled(),"click with idle top not intercepted");
  player.fakeIdle=false;
  later(5,()->{
    Inventory newPage=menu();require(newPage==inv&&player.getWindowId(newPage)==window,"transition reopened chest");
    require(newPage.getItem(38).getCustomName().contains("SECOND LINK")&&newPage.getItem(38).getStackNetId()!=oldNet,"new page contents stale");
    require(selections==1&&player.packets.subList(start,player.packets.size()).stream().noneMatch(p->p instanceof ContainerClosePacket),"navigation emitted close");
    require(packet(tap(newPage,38,oldNet,101)).isCancelled(),"stale previous page packet not rejected");
    require(packet(tap(newPage,38,0,102)).isCancelled(),"unidentified stale page packet not rejected");
    later(3,()->{
      require(selections==1,"old page click activated successor");
      ui.close(player);int oldWindow=window;open("AFTER EXPLICIT CLOSE");
      later(22,()->late(oldWindow));
    });
  });
 }
 private void late(int oldWindow){
  Inventory next=menu();int current=player.getWindowId(next);
  ContainerClosePacket late=new ContainerClosePacket();late.windowId=-1;late.type=ContainerType.CONTAINER;late.wasServerInitiated=false;
  require(packet(late).isCancelled(),"late -1 ack fell through");
  require(player.getWindowId(next)==current&&ui.hasOpenOrPending(player),"late -1 destroyed new page");
  ContainerClosePacket old=new ContainerClosePacket();old.windowId=oldWindow;old.type=ContainerType.CONTAINER;old.wasServerInitiated=false;
  require(packet(old).isCancelled(),"exact old ID ack fell through");
  int before=player.packets.size();ContainerClosePacket close=new ContainerClosePacket();close.windowId=current;close.type=ContainerType.CONTAINER;close.wasServerInitiated=false;
  require(packet(close).isCancelled(),"explicit fake close fell through");
  require(player.getWindowId(next)<0,"explicit close failed");
  require(player.packets.subList(before,player.packets.size()).stream().noneMatch(p->p instanceof ContainerClosePacket c&&c.windowId==current&&!c.wasServerInitiated),"false response emitted");
  open("GHOST FIRST");
  later(22,()->{
    Inventory ghost=menu();int ghostId=player.getWindowId(ghost);
    // Client has closed the visible chest but no close packet reached us.
    // A brand new independent open must NOT only replace invisible contents.
    open("FRESH SECOND");
    later(22,()->{
      Inventory fresh=menu();require(fresh!=ghost&&player.getWindowId(fresh)!=ghostId,"independent open kept invisible ghost");
      require(player.getWindowId(ghost)<0,"old ghost remains registered");
      packet(new CommandRequestPacket());require(!ui.hasOpenOrPending(player)&&player.getWindowId(fresh)<0,"network command failed to reset ghost");
      open("FRESH THIRD");
      later(32,()->{
        Inventory third=menu();
        ContainerClosePacket ambiguous=new ContainerClosePacket();ambiguous.windowId=-1;ambiguous.type=ContainerType.NONE;ambiguous.wasServerInitiated=false;
        require(packet(ambiguous).isCancelled(),"manual -1 NONE not consumed");
        require(!ui.hasOpenOrPending(player)&&player.getWindowId(third)<0,"manual -1 NONE left ghost");
        open("FRESH FOURTH");
        later(22,()->{
          Inventory fourth=menu();require(fourth!=third,"fourth open failed");
          packet(new CommandRequestPacket());require(!ui.hasOpenOrPending(player),"command reset failed second time");
          getLogger().info("UI081_REOPEN_PASS: absent close, independent open, command reset, manual -1 NONE and repeat reopen");
          formStart();
        });
      });
    });
  });
 }
 private void formStart(){
  ui.onCommand(player,getServer().getCommandMap().getCommand("uimode"),"uimode",new String[]{"form"});
  ui.open(player,"FORM PAGE ONE",List.of(new ChestUI.Button(22,339,"FIRST BUTTON",q->{
     selections++;ui.open(q,"FORM PAGE TWO",List.of(new ChestUI.Button(22,340,"SECOND BUTTON",v->selections++)));
  })));
  later(12,this::form);
 }
 private void form(){
  FormWindowSimple old=player.lastForm;require(old!=null&&old.getTitle().contains("FORM PAGE ONE")&&player.formOpen,"form missing");
  int id=player.packets.stream().filter(p->p instanceof ModalFormRequestPacket).map(p->((ModalFormRequestPacket)p).formId).reduce((a,b)->b).orElseThrow();
  int choice=-1;for(int i=0;i<old.getButtons().size();i++)if(old.getButtons().get(i).getText().contains("FIRST BUTTON"))choice=i;
  require(choice>=0,"native form button missing");old.setResponse(player.protocol,Integer.toString(choice));player.formOpen=false;
  ui.formResponse(new PlayerFormRespondedEvent(player,id,old));
  later(8,()->{
    require(selections==2&&player.lastForm!=old&&player.lastForm.getTitle().contains("FORM PAGE TWO")&&player.formOpen,"form navigation failed");
    ui.close(player);require(!ui.hasOpenOrPending(player),"stale form state");
    getLogger().info("UI08_SMOKE_PASS: real 54-slot inventory page replacement same window, idle top and stale IDs handled, delayed -1/old-ID ACK did not close new page, explicit close no false response, native form transitions, no duplicate clicks.");
  });
 }
}
