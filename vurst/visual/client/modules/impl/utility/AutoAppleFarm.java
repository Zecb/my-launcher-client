package vurst.visual.client.modules.impl.utility;

import com.darkmagician6.eventapi.EventTarget;
import com.google.gson.JsonObject;
import net.minecraft.block.Blocks;
import net.minecraft.client.MinecraftClient;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.item.HoeItem;
import net.minecraft.item.AxeItem;
import net.minecraft.screen.slot.SlotActionType;
import net.minecraft.registry.tag.BlockTags;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.math.MathHelper;
import vurst.visual.base.events.impl.player.EventUpdate;
import vurst.visual.client.modules.api.Category;
import vurst.visual.client.modules.api.Module;
import vurst.visual.client.modules.api.ModuleAnnotation;
import vurst.visual.client.modules.api.setting.Setting;
import vurst.visual.client.modules.impl.utility.autoapple.*;
import vurst.visual.utility.game.other.MessageUtil;
import java.util.*;

@ModuleAnnotation(name="Auto Apple Farm", category=Category.MOVEMENT, description="Автоматическая ферма одиночных дубов")
public final class AutoAppleFarm extends Module {
    public static final AutoAppleFarm INSTANCE = new AutoAppleFarm();
    private final MinecraftClient client = MinecraftClient.getInstance();
    private final FarmSettings settings = new FarmSettings();
    private FarmAnchor anchor;
    private AutoAppleFarmState state = AutoAppleFarmState.IDLE;
    private final Set<BlockPos> leaves = new LinkedHashSet<>(), logs = new LinkedHashSet<>();
    private Iterator<BlockPos> breaking;
    private BlockPos currentBreak;
    private boolean breakStarted;
    private int pendingDropSlot=-1, pendingDropCount=-1;
    private long stateAt, actionAt, nextAction; private int retries, boneUses, cycle; private String error="";
    private AutoAppleFarm() {}
    @Override public List<Setting> getSettings(){ return settings.all(); }
    @Override public void onEnable(){ super.onEnable(); state=AutoAppleFarmState.PRECHECK; stateAt=System.currentTimeMillis(); error=""; }
    @Override public void onDisable(){ if(client.interactionManager!=null)client.interactionManager.cancelBlockBreaking(); state=AutoAppleFarmState.IDLE; leaves.clear(); logs.clear(); breaking=null; currentBreak=null; breakStarted=false; super.onDisable(); }
    @Override public JsonObject save(){ JsonObject o=super.save(); if(anchor!=null)o.add("Farm Anchor",anchor.toJson()); return o; }
    @Override public void load(JsonObject o){ super.load(o); if(o!=null&&o.has("Farm Anchor")) anchor=FarmAnchor.fromJson(o.getAsJsonObject("Farm Anchor")); }
    @EventTarget public void onUpdate(EventUpdate e){ if(!isEnabled()||client.player==null||client.world==null)return; long now=System.currentTimeMillis(); if(now<nextAction)return;
        switch(state){
            case PRECHECK -> { if(anchor==null){pause("Точка фермы не задана");break;} if(!client.world.isChunkLoaded(anchor.pos().getX()>>4,anchor.pos().getZ()>>4)){pause("Чанк точки фермы не загружен");break;} if(find(Items.OAK_SAPLING)<0){pause("Нет дубовых саженцев");break;} if(find(Items.BONE_MEAL)<0){pause("Нет костной муки");break;} transition(AutoAppleFarmState.CHECK_PLANTING_SPOT); }
            case CHECK_PLANTING_SPOT -> { BlockPos p=anchor.pos(); if(client.world.getBlockState(p).isOf(Blocks.OAK_SAPLING)){ transition(AutoAppleFarmState.SELECT_BONE_MEAL); } else if(!client.world.getBlockState(p).isAir()){ pause("Точка посадки занята"); } else transition(AutoAppleFarmState.SELECT_SAPLING); }
            case SELECT_SAPLING -> { int s=find(Items.OAK_SAPLING); if(s<0||!switchTo(s)){pause("Нет дубовых саженцев в доступном инвентаре");break;} transition(AutoAppleFarmState.PLANT_SAPLING); }
            case PLANT_SAPLING -> { use(anchor.pos()); actionAt=now; transition(AutoAppleFarmState.WAIT_FOR_PLANT_CONFIRMATION); }
            case WAIT_FOR_PLANT_CONFIRMATION -> { if(client.world.getBlockState(anchor.pos()).isOf(Blocks.OAK_SAPLING)){ transition(AutoAppleFarmState.SELECT_BONE_MEAL); } else if(now-actionAt>settings.placeTimeoutMs()){ if(++retries>=settings.retries())recover("Посадка не подтверждена"); else transition(AutoAppleFarmState.PLANT_SAPLING); } }
            case SELECT_BONE_MEAL -> { int s=find(Items.BONE_MEAL); if(s<0||!switchTo(s)){pause("Костная мука закончилась");break;} boneUses=0; transition(AutoAppleFarmState.APPLY_BONE_MEAL); }
            case APPLY_BONE_MEAL -> { if(!client.world.getBlockState(anchor.pos()).isOf(Blocks.OAK_SAPLING)){transition(AutoAppleFarmState.SCAN_TREE);break;} if(boneUses++>=settings.maximumBoneMealUses.getCurrent()){pause("Дерево не выросло");break;} use(anchor.pos()); nextAction=now+(long)settings.boneMealUseDelay.getCurrent(); transition(AutoAppleFarmState.WAIT_FOR_GROWTH); }
            case WAIT_FOR_GROWTH -> { if(grown()){transition(AutoAppleFarmState.SCAN_TREE);} else if(now-stateAt>settings.maximumGrowthTime.getCurrent()*1000L)pause("Дерево не выросло"); else {transition(AutoAppleFarmState.APPLY_BONE_MEAL);} }
            case SCAN_TREE -> { scan(); transition(AutoAppleFarmState.BUILD_BREAK_QUEUE); }
            case BUILD_BREAK_QUEUE -> { if(leaves.size()+logs.size()>settings.maximumBlocks()){error("Обнаружена слишком большая структура — разрушение отменено");break;} breaking=leaves.iterator(); transition(leaves.isEmpty()?AutoAppleFarmState.BREAK_LOGS:AutoAppleFarmState.BREAK_LEAVES); }
            case BREAK_LEAVES, BREAK_LOGS -> {
                if(currentBreak!=null) {
                    boolean expected=state==AutoAppleFarmState.BREAK_LEAVES
                        ? client.world.getBlockState(currentBreak).isOf(Blocks.OAK_LEAVES)
                        : client.world.getBlockState(currentBreak).isOf(Blocks.OAK_LOG)||client.world.getBlockState(currentBreak).isOf(Blocks.OAK_WOOD);
                    if(!expected) { currentBreak=null; breakStarted=false; client.interactionManager.cancelBlockBreaking(); break; }
                    selectTool(state==AutoAppleFarmState.BREAK_LEAVES);
                    rotateTo(currentBreak);
                    if(!breakStarted) {
                        breakStarted=client.interactionManager.attackBlock(currentBreak,Direction.UP);
                        actionAt=now;
                    } else client.interactionManager.updateBlockBreakingProgress(currentBreak,Direction.UP);
                    if(now-actionAt>settings.actionTimeoutMs()) { client.interactionManager.cancelBlockBreaking(); currentBreak=null; breakStarted=false; }
                    return;
                }
                if (breaking==null || !breaking.hasNext()) {
                    if (state==AutoAppleFarmState.BREAK_LEAVES) {
                        // Leaves can remain after a server update or a partial first pass: rescan them.
                        scan();
                        if (!leaves.isEmpty()) { breaking=leaves.iterator(); nextAction=now+100; break; }
                        scanLogsAroundAnchor();
                        breaking=logs.iterator(); transition(AutoAppleFarmState.BREAK_LOGS);
                    } else transition(AutoAppleFarmState.COLLECT_DROPS);
                    break;
                }
                currentBreak=breaking.next();
                breakStarted=false;
            }
            case COLLECT_DROPS -> { transition(AutoAppleFarmState.CLEAN_INVENTORY); }
            case CLEAN_INVENTORY -> {
                if(pendingDropSlot>=0) {
                    int count=client.player.getInventory().getStack(pendingDropSlot).getCount();
                    if(count!=pendingDropCount || client.player.getInventory().getStack(pendingDropSlot).isEmpty()) { pendingDropSlot=-1; pendingDropCount=-1; }
                    else if(now-actionAt<1500L) break;
                    else { pendingDropSlot=-1; pendingDropCount=-1; }
                }
                int drop=findFarmOutput();
                if(drop>=0) { dropSlot(drop); break; }
                cycle++; MessageUtil.displayInfo("Auto Apple Farm: цикл №"+cycle+" завершён"); transition(AutoAppleFarmState.WAIT_BEFORE_NEXT_CYCLE);
            }
            case WAIT_BEFORE_NEXT_CYCLE -> { nextAction=now+500; transition(AutoAppleFarmState.PRECHECK); }
            default -> {}
        }
    }
    private boolean grown(){ for(int x=-2;x<=2;x++)for(int y=0;y<=8;y++)for(int z=-2;z<=2;z++){var s=client.world.getBlockState(anchor.pos().add(x,y,z));if(s.isIn(BlockTags.LOGS)||s.isIn(BlockTags.LEAVES))return true;} return false; }
    private void scan(){leaves.clear();logs.clear();BlockPos start=anchor.pos();ArrayDeque<BlockPos> q=new ArrayDeque<>();Set<Long> seen=new HashSet<>();q.add(start);while(!q.isEmpty()&&seen.size()<settings.maximumBlocks()){BlockPos p=q.remove();if(!seen.add(p.asLong()))continue;var s=client.world.getBlockState(p);if(s.isOf(Blocks.OAK_LOG)||s.isOf(Blocks.OAK_WOOD))logs.add(p);else if(s.isOf(Blocks.OAK_LEAVES))leaves.add(p);else continue;for(int dx=-1;dx<=1;dx++)for(int dy=-1;dy<=1;dy++)for(int dz=-1;dz<=1;dz++){if(dx==0&&dy==0&&dz==0)continue;BlockPos n=p.add(dx,dy,dz);if(Math.abs(n.getX()-start.getX())<=settings.horizontalRadius()&&Math.abs(n.getZ()-start.getZ())<=settings.horizontalRadius()&&Math.abs(n.getY()-start.getY())<=settings.verticalRadius())q.add(n);}}}
    private void scanLogsAroundAnchor(){
        BlockPos a=anchor.pos();
        for(int x=-settings.horizontalRadius();x<=settings.horizontalRadius();x++) for(int y=0;y<=settings.verticalRadius();y++) for(int z=-settings.horizontalRadius();z<=settings.horizontalRadius();z++) {
            BlockPos p=a.add(x,y,z); var s=client.world.getBlockState(p);
            if(s.isOf(Blocks.OAK_LOG)||s.isOf(Blocks.OAK_WOOD)) logs.add(p);
        }
    }
    private int find(net.minecraft.item.Item item){for(int i=0;i<36;i++)if(client.player.getInventory().getStack(i).isOf(item))return i;return -1;}
    private void selectTool(boolean leaf) {
        int selected=-1;
        for(int i=0;i<36;i++) {
            ItemStack stack=client.player.getInventory().getStack(i);
            if ((leaf && stack.getItem() instanceof HoeItem) || (!leaf && stack.getItem() instanceof AxeItem)) { selected=i; break; }
        }
        if(selected>=0) switchTo(selected);
    }
    private boolean switchTo(int slot) {
        if(slot<9){ client.player.getInventory().setSelectedSlot(slot); return true; }
        var invSlot=client.player.currentScreenHandler.slots.stream().filter(s->s.inventory==client.player.getInventory()&&s.getIndex()==slot).findFirst().orElse(null);
        if(invSlot==null||client.interactionManager==null)return false;
        client.interactionManager.clickSlot(client.player.currentScreenHandler.syncId,invSlot.id,client.player.getInventory().selectedSlot,SlotActionType.SWAP,client.player);
        return true;
    }
    private int findFarmOutput(){
        for(int i=0;i<36;i++){
            ItemStack s=client.player.getInventory().getStack(i);
            if(s.isEmpty())continue;
            if(s.isOf(Items.APPLE)&&!settings.keepApples.isEnabled()||s.isOf(Items.STICK)||s.isOf(Items.OAK_LOG)||s.isOf(Items.OAK_WOOD)||s.isOf(Items.OAK_LEAVES))return i;
        }
        return -1;
    }
    private void dropSlot(int inventoryIndex){
        var slot=client.player.currentScreenHandler.slots.stream().filter(s->s.inventory==client.player.getInventory()&&s.getIndex()==inventoryIndex).findFirst().orElse(null);
        if(slot==null||client.interactionManager==null)return;
        pendingDropSlot=inventoryIndex; pendingDropCount=client.player.getInventory().getStack(inventoryIndex).getCount(); actionAt=System.currentTimeMillis();
        client.interactionManager.clickSlot(client.player.currentScreenHandler.syncId,slot.id,1,SlotActionType.THROW,client.player);
        nextAction=actionAt+150L;
    }
    private void rotateTo(BlockPos p){
        if(!settings.rotateToBlock.isEnabled())return;
        Vec3d eye=client.player.getEyePos(), target=Vec3d.ofCenter(p); double dx=target.x-eye.x,dy=target.y-eye.y,dz=target.z-eye.z;
        double horizontal=Math.sqrt(dx*dx+dz*dz); if(horizontal<1.0E-6)return;
        float yaw=(float)(Math.toDegrees(Math.atan2(dz,dx))-90.0); float pitch=(float)-Math.toDegrees(Math.atan2(dy,horizontal));
        if(Float.isFinite(yaw)&&Float.isFinite(pitch)){client.player.setYaw(MathHelper.wrapDegrees(yaw));client.player.setPitch(MathHelper.clamp(pitch,-90f,90f));}
    }
    private void use(BlockPos p){rotateTo(p);if(client.interactionManager!=null)client.interactionManager.interactBlock(client.player,Hand.MAIN_HAND,new BlockHitResult(Vec3d.ofCenter(p),Direction.UP,p,false));}
    private void transition(AutoAppleFarmState s){state=s;stateAt=System.currentTimeMillis();retries=0;}
    private void pause(String s){error=s;state=AutoAppleFarmState.PAUSED;MessageUtil.displayWarning("Auto Apple Farm: "+s);}
    private void recover(String s){error=s;state=AutoAppleFarmState.RECOVERY;MessageUtil.displayWarning("Auto Apple Farm: "+s);}
    private void error(String s){error=s;state=AutoAppleFarmState.ERROR;MessageUtil.displayError("Auto Apple Farm: "+s);}
    public void commandSet(){
        if(client.player==null)return;
        BlockPos target = null;
        if(client.crosshairTarget instanceof net.minecraft.util.hit.BlockHitResult hit) target = hit.getBlockPos().up();
        if(target==null) target=client.player.getBlockPos();
        anchor=FarmAnchor.of(target);
        MessageUtil.displayInfo("Auto Apple Farm: точка установлена "+anchor.pos()+". Запустите .autoapplefarm start");
    }
    public void commandStart(){if(!isEnabled())setToggled(true); else state=AutoAppleFarmState.PRECHECK;}
    public void commandStop(){if(isEnabled())setToggled(false);}
    public void commandReset(){anchor=null;state=AutoAppleFarmState.IDLE;MessageUtil.displayInfo("Auto Apple Farm: точка сброшена");}
    public void commandStatus(){MessageUtil.displayInfo("Auto Apple Farm: "+state+"; цикл "+cycle+(error.isEmpty()?"":"; "+error));}
    public AutoAppleFarmState getState(){return state;} public FarmAnchor getAnchor(){return anchor;}
}
