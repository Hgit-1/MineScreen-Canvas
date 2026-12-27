package dev.minescreen;

import javax.annotation.Nullable;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import com.mojang.serialization.MapCodec;

/** A one-block anchor for a screen surface. Its block entity may render a wider plane. */
public final class ScreenBlock extends BaseEntityBlock {
    public static final MapCodec<ScreenBlock> CODEC = simpleCodec(ScreenBlock::new);
    public static final DirectionProperty FACING = BlockStateProperties.FACING;
    public static final net.minecraft.world.level.block.state.properties.EnumProperty<TextDisplayBlock.MountMode> MOUNT =
            TextDisplayBlock.MOUNT;
    public static final IntegerProperty LIGHT = IntegerProperty.create("light", 0, 15);

    public ScreenBlock(Properties properties) {
        super(properties.lightLevel(state -> state.getValue(LIGHT)));
        registerDefaultState(stateDefinition.any()
                .setValue(FACING, Direction.NORTH)
                .setValue(MOUNT, TextDisplayBlock.MountMode.WALL)
                .setValue(LIGHT, 0));
    }

    @Override
    protected MapCodec<? extends BaseEntityBlock> codec() {
        return CODEC;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING, MOUNT, LIGHT);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        Level level = context.getLevel();
        BlockPos pos = context.getClickedPos();
        Direction clickedFace = context.getClickedFace();
        BlockState clickedState = level.getBlockState(pos.relative(clickedFace.getOpposite()));

        Direction facing;
        TextDisplayBlock.MountMode mount;
        if (clickedState.is(this) && clickedFace.getAxis() != clickedState.getValue(FACING).getAxis()) {
            facing = clickedState.getValue(FACING);
            mount = clickedState.getValue(MOUNT);
        } else if (clickedFace.getAxis().isHorizontal()) {
            facing = clickedFace;
            mount = TextDisplayBlock.MountMode.WALL;
        } else if (context.getPlayer() != null && Math.abs(context.getPlayer().getXRot()) > 65.0F) {
            facing = clickedFace;
            mount = TextDisplayBlock.MountMode.WALL;
        } else {
            facing = context.getHorizontalDirection().getOpposite();
            mount = inheritAdjacentMount(level, pos, facing);
        }
        return defaultBlockState().setValue(FACING, facing).setValue(MOUNT, mount);
    }

    private TextDisplayBlock.MountMode inheritAdjacentMount(BlockGetter level, BlockPos pos,
            Direction facing) {
        Direction right = ScreenGeometry.rightDirection(facing);
        Direction up = ScreenGeometry.upDirection(facing);
        for (Direction offset : new Direction[] { up, up.getOpposite(), right, right.getOpposite() }) {
            BlockState neighbor = level.getBlockState(pos.relative(offset));
            if (neighbor.is(this) && neighbor.getValue(FACING) == facing) {
                return neighbor.getValue(MOUNT);
            }
        }
        return TextDisplayBlock.MountMode.CENTER;
    }

    @Override
    public RenderShape getRenderShape(BlockState state) {
        return RenderShape.MODEL;
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new ScreenBlockEntity(pos, state);
    }

    @Override
    @Nullable
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state,
            BlockEntityType<T> blockEntityType) {
        return null;
    }

    @Override
    public float getShadeBrightness(BlockState state, BlockGetter level, BlockPos pos) {
        return 1.0F;
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos,
            CollisionContext context) {
        Direction facing = state.getValue(FACING);
        if (state.getValue(MOUNT) == TextDisplayBlock.MountMode.CENTER) {
            return switch (facing) {
                case EAST, WEST -> box(6.0D, 0.0D, 0.0D, 10.0D, 16.0D, 16.0D);
                case UP, DOWN -> box(0.0D, 6.0D, 0.0D, 16.0D, 10.0D, 16.0D);
                default -> box(0.0D, 0.0D, 6.0D, 16.0D, 16.0D, 10.0D);
            };
        }
        return switch (facing) {
            case NORTH -> box(0.0D, 0.0D, 12.0D, 16.0D, 16.0D, 16.0D);
            case SOUTH -> box(0.0D, 0.0D, 0.0D, 16.0D, 16.0D, 4.0D);
            case EAST -> box(0.0D, 0.0D, 0.0D, 4.0D, 16.0D, 16.0D);
            case WEST -> box(12.0D, 0.0D, 0.0D, 16.0D, 16.0D, 16.0D);
            case UP -> box(0.0D, 0.0D, 0.0D, 16.0D, 4.0D, 16.0D);
            case DOWN -> box(0.0D, 12.0D, 0.0D, 16.0D, 16.0D, 16.0D);
        };
    }

    @Override
    public float getDestroyProgress(BlockState state, Player player, BlockGetter level, BlockPos pos) {
        if (!player.isCreative() && !player.getMainHandItem().isCorrectToolForDrops(state)) {
            return 0.0F;
        }
        return super.getDestroyProgress(state, player, level, pos);
    }
}
