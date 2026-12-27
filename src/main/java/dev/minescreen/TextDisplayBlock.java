package dev.minescreen;

import javax.annotation.Nullable;

import com.mojang.serialization.MapCodec;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

/** A thin, server-synchronized information board facing the player that placed it. */
public final class TextDisplayBlock extends BaseEntityBlock {
    public enum MountMode implements StringRepresentable {
        WALL("wall"),
        CENTER("center");

        private final String serializedName;

        MountMode(String serializedName) {
            this.serializedName = serializedName;
        }

        @Override
        public String getSerializedName() {
            return serializedName;
        }
    }

    public static final MapCodec<TextDisplayBlock> CODEC = simpleCodec(TextDisplayBlock::new);
    public static final DirectionProperty FACING = BlockStateProperties.HORIZONTAL_FACING;
    public static final EnumProperty<MountMode> MOUNT = EnumProperty.create("mount", MountMode.class);
    public static final BooleanProperty CONNECTED_UP = BooleanProperty.create("up");
    public static final BooleanProperty CONNECTED_DOWN = BooleanProperty.create("down");
    public static final BooleanProperty CONNECTED_LEFT = BooleanProperty.create("left");
    public static final BooleanProperty CONNECTED_RIGHT = BooleanProperty.create("right");

    public TextDisplayBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any()
                .setValue(FACING, Direction.NORTH)
                .setValue(MOUNT, MountMode.WALL)
                .setValue(CONNECTED_UP, false)
                .setValue(CONNECTED_DOWN, false)
                .setValue(CONNECTED_LEFT, false)
                .setValue(CONNECTED_RIGHT, false));
    }

    @Override
    protected MapCodec<? extends BaseEntityBlock> codec() {
        return CODEC;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<net.minecraft.world.level.block.Block,
            BlockState> builder) {
        builder.add(FACING, MOUNT, CONNECTED_UP, CONNECTED_DOWN, CONNECTED_LEFT, CONNECTED_RIGHT);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        Level level = context.getLevel();
        BlockPos pos = context.getClickedPos();
        Direction clickedFace = context.getClickedFace();
        BlockState clickedState = level.getBlockState(pos.relative(clickedFace.getOpposite()));

        Direction facing;
        MountMode mount;
        if (clickedState.is(this) && clickedFace.getAxis() != clickedState.getValue(FACING).getAxis()) {
            facing = clickedState.getValue(FACING);
            mount = clickedState.getValue(MOUNT);
        } else if (clickedFace.getAxis().isHorizontal()) {
            facing = clickedFace;
            mount = MountMode.WALL;
        } else {
            facing = context.getHorizontalDirection().getOpposite();
            mount = inheritAdjacentMount(level, pos, facing);
        }
        return withConnections(level, pos, defaultBlockState()
                .setValue(FACING, facing)
                .setValue(MOUNT, mount));
    }

    @Override
    protected BlockState updateShape(BlockState state, Direction direction, BlockState neighborState,
            LevelAccessor level, BlockPos pos, BlockPos neighborPos) {
        return withConnections(level, pos, state);
    }

    private MountMode inheritAdjacentMount(BlockGetter level, BlockPos pos, Direction facing) {
        Direction right = ScreenGeometry.rightDirection(facing);
        for (Direction offset : new Direction[] { Direction.UP, Direction.DOWN, right, right.getOpposite() }) {
            BlockState neighbor = level.getBlockState(pos.relative(offset));
            if (neighbor.is(this) && neighbor.getValue(FACING) == facing) {
                return neighbor.getValue(MOUNT);
            }
        }
        return MountMode.CENTER;
    }

    public BlockState syncConnections(BlockGetter level, BlockPos pos, BlockState state) {
        return withConnections(level, pos, state);
    }

    private BlockState withConnections(BlockGetter level, BlockPos pos, BlockState state) {
        Direction facing = state.getValue(FACING);
        MountMode mount = state.getValue(MOUNT);
        Direction right = ScreenGeometry.rightDirection(facing);
        Direction left = right.getOpposite();
        return state
                .setValue(CONNECTED_UP, matchesNeighbor(level.getBlockState(pos.above()), facing, mount))
                .setValue(CONNECTED_DOWN, matchesNeighbor(level.getBlockState(pos.below()), facing, mount))
                .setValue(CONNECTED_LEFT, matchesNeighbor(level.getBlockState(pos.relative(left)), facing, mount))
                .setValue(CONNECTED_RIGHT, matchesNeighbor(level.getBlockState(pos.relative(right)), facing, mount));
    }

    private boolean matchesNeighbor(BlockState neighbor, Direction facing, MountMode mount) {
        return neighbor.is(this)
                && neighbor.getValue(FACING) == facing
                && neighbor.getValue(MOUNT) == mount;
    }

    @Override
    public RenderShape getRenderShape(BlockState state) {
        return RenderShape.MODEL;
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new TextDisplayBlockEntity(pos, state);
    }

    @Override
    public void setPlacedBy(Level level, BlockPos pos, BlockState state,
            @Nullable LivingEntity placer, ItemStack stack) {
        super.setPlacedBy(level, pos, state, placer, stack);
        if (!level.isClientSide && placer instanceof Player player
                && level.getBlockEntity(pos) instanceof TextDisplayBlockEntity display) {
            display.setOwnerIfAbsent(player.getUUID());
        }
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos,
            CollisionContext context) {
        Direction facing = state.getValue(FACING);
        if (state.getValue(MOUNT) == MountMode.CENTER) {
            return switch (facing) {
                case EAST, WEST -> box(5.6D, 0.0D, 0.0D, 10.4D, 16.0D, 16.0D);
                default -> box(0.0D, 0.0D, 5.6D, 16.0D, 16.0D, 10.4D);
            };
        }
        return switch (facing) {
            case NORTH -> box(0.0D, 0.0D, 12.6D, 16.0D, 16.0D, 16.0D);
            case SOUTH -> box(0.0D, 0.0D, 0.0D, 16.0D, 16.0D, 3.4D);
            case EAST -> box(0.0D, 0.0D, 0.0D, 3.4D, 16.0D, 16.0D);
            case WEST -> box(12.6D, 0.0D, 0.0D, 16.0D, 16.0D, 16.0D);
            default -> box(0.0D, 0.0D, 12.6D, 16.0D, 16.0D, 16.0D);
        };
    }
}
