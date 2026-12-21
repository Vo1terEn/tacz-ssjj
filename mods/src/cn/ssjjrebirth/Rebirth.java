package cn.ssjjrebirth;

import com.mojang.serialization.Codec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.GlassBlock;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.FlatLevelSource;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.flat.FlatLevelGeneratorSettings;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.minecraft.world.level.material.PushReaction;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.minecraftforge.event.BuildCreativeModeTabContentsEvent;
import net.minecraftforge.event.entity.EntityAttributeCreationEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.registries.RegisterEvent;

/** Registration stays inside the existing arsenal container on both physical sides. */
@Mod.EventBusSubscriber(modid = Rebirth.MOD, bus = Mod.EventBusSubscriber.Bus.MOD)
public final class Rebirth {
    public static final String MOD = "eye_judgment_arsenal";
    public static final ResourceKey<Level> WORLD = ResourceKey.create(Registries.DIMENSION, id("rebirth"));
    public static Block panel, gate, lift, trim;
    public static Item pass;
    public static net.minecraft.world.inventory.MenuType<DifficultyMenu> difficulty;
    public static EntityType<Agent> agent;
    public static EntityType<ArenaTarget> target;
    public static EntityType<Guard> guard;
    public static EntityType<OrbShot> orbShot;
    public static net.minecraft.world.effect.MobEffect pinned;

    private Rebirth() {}

    // Public builds keep the dimension and existing items for save compatibility.
    // The matching crafting recipe also has a forge:false condition.
    public static boolean entryEnabled() { return false; }

    public static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath("ssjjrpg",path);
    }

    public static boolean inside(Level level) {
        return level != null && level.dimension().equals(WORLD);
    }

    private static BlockBehaviour.Properties alloy() {
        return BlockBehaviour.Properties.of().strength(-1f, 3600000f).noLootTable().noOcclusion()
            .pushReaction(PushReaction.BLOCK).isSuffocating((s,l,p) -> false)
            .isViewBlocking((s,l,p) -> false);
    }

    @SubscribeEvent
    public static void register(RegisterEvent event) {
        event.register(Registries.MENU,id("rebirth_difficulty"),() -> difficulty =
            new net.minecraft.world.inventory.MenuType<>(DifficultyMenu::new,net.minecraft.world.flag.FeatureFlags.DEFAULT_FLAGS));
        event.register(Registries.ITEM, id("rebirth_pass"), () -> pass = new TransitPass());
        event.register(Registries.BLOCK, id("rebirth_panel"), () -> panel = new Panel());
        event.register(Registries.BLOCK, id("rebirth_gate"), () -> gate =
            new GlassBlock(alloy().sound(SoundType.GLASS).lightLevel(s -> 11)) {
                @Override public RenderShape getRenderShape(BlockState state) { return RenderShape.INVISIBLE; }
            });
        event.register(Registries.BLOCK, id("rebirth_trim"), () -> trim =
            new Block(alloy().sound(SoundType.METAL).dynamicShape()) {
                @Override public VoxelShape getShape(BlockState s,BlockGetter l,BlockPos p,CollisionContext context) {
                    return Layout.boundary(p.getX(),p.getZ());
                }
                @Override public RenderShape getRenderShape(BlockState state) { return RenderShape.INVISIBLE; }
            });
        event.register(Registries.BLOCK, id("rebirth_lift"), () -> lift =
            new Lifts.Cover(alloy().sound(SoundType.METAL)));
        event.register(Registries.CHUNK_GENERATOR, id("rebirth"), () -> ArenaGenerator.CODEC);
        event.register(Registries.MOB_EFFECT,id("rebirth_pinned"),() -> pinned =
            new net.minecraft.world.effect.MobEffect(net.minecraft.world.effect.MobEffectCategory.HARMFUL,0x8999ad) {});
        event.register(Registries.ENTITY_TYPE,id("rebirth_target"),() -> target =
            EntityType.Builder.<ArenaTarget>of(ArenaTarget::new,MobCategory.MISC).sized(.75f,.75f)
                .fireImmune().noSummon().noSave().clientTrackingRange(4).updateInterval(1)
                .build(id("rebirth_target").toString()));
        event.register(Registries.ENTITY_TYPE,id("rebirth_orb_shot"),() -> orbShot =
            EntityType.Builder.<OrbShot>of(OrbShot::new,MobCategory.MISC).sized(.18f,.18f)
                .fireImmune().noSummon().noSave().clientTrackingRange(6).updateInterval(1)
                .build(id("rebirth_orb_shot").toString()));
        event.register(Registries.ENTITY_TYPE,id("rebirth_guard"),() -> guard =
            EntityType.Builder.<Guard>of(Guard::new,MobCategory.MISC).sized(.65f,1.82f)
                .noSummon().noSave().clientTrackingRange(4).updateInterval(2)
                .build(id("rebirth_guard").toString()));
        event.register(Registries.ENTITY_TYPE, id("rebirth_agent"), () -> agent =
            EntityType.Builder.<Agent>of(Agent::new, MobCategory.MISC).sized(1.5f,3.3f)
                .fireImmune().noSummon().noSave().clientTrackingRange(12).updateInterval(1)
                .build(id("rebirth_agent").toString()));
    }

    @SubscribeEvent
    public static void attributes(EntityAttributeCreationEvent event) {
        event.put(guard,Mob.createMobAttributes().add(Attributes.MAX_HEALTH,16)
            .add(Attributes.MOVEMENT_SPEED,.24).add(Attributes.FOLLOW_RANGE,36)
            .add(Attributes.ATTACK_DAMAGE,2).build());
        event.put(agent, Mob.createMobAttributes().add(Attributes.MAX_HEALTH, Agent.UNITS)
            .add(Attributes.KNOCKBACK_RESISTANCE, 1).add(Attributes.MOVEMENT_SPEED, 0)
            .add(Attributes.FOLLOW_RANGE, 100).add(Attributes.ATTACK_DAMAGE, 6).build());
    }

    @SubscribeEvent
    public static void creative(BuildCreativeModeTabContentsEvent event) {
        if (entryEnabled() && event.getTabKey().equals(CreativeModeTabs.TOOLS_AND_UTILITIES)) event.accept(pass);
    }

    /** The client surface is the corresponding textured SCE mesh, including sloped ramps. */
    static final class Panel extends Block {
        static final IntegerProperty HEIGHT = IntegerProperty.create("height",1,16);
        private static final VoxelShape[] SHAPES = new VoxelShape[17];
        static {
            for (int i=1;i<=16;i++) SHAPES[i] = Block.box(0,0,0,16,i,16);
        }

        Panel() {
            super(alloy().sound(SoundType.METAL));
            registerDefaultState(stateDefinition.any().setValue(HEIGHT,16));
        }

        @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
            builder.add(HEIGHT);
        }

        @Override public VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
            return SHAPES[state.getValue(HEIGHT)];
        }

        @Override public RenderShape getRenderShape(BlockState state) {
            return RenderShape.INVISIBLE;
        }
    }

    /** Generate only the local tile. No pre-generating a 15 x 15 chunk square on item use. */
    public static final class ArenaGenerator extends FlatLevelSource {
        static final Codec<ArenaGenerator> CODEC = FlatLevelGeneratorSettings.CODEC.fieldOf("settings")
            .xmap(ArenaGenerator::new, ArenaGenerator::settings).codec();

        public ArenaGenerator(FlatLevelGeneratorSettings settings) {
            super(settings);
        }

        @Override protected Codec<? extends ChunkGenerator> codec() {
            return CODEC;
        }

        @Override public void buildSurface(WorldGenRegion region, StructureManager structures,
                                            RandomState random, ChunkAccess chunk) {
            var cp = chunk.getPos();
            if (cp.x < -6 || cp.x > 9 || cp.z < -8 || cp.z > 6) return;
            var name = id("rebirth/" + cp.x + "_" + cp.z);
            var origin = new BlockPos(cp.getMinBlockX(),60,cp.getMinBlockZ());
            region.getLevel().getStructureManager().get(name).ifPresent(tile -> {
                var settings = new StructurePlaceSettings().setIgnoreEntities(true)
                    .setKeepLiquids(false).setKnownShape(true);
                tile.placeInWorld(region,origin,origin,settings,region.getRandom(),Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
            });
        }
    }
}
