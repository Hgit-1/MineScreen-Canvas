package dev.minescreen;

import javax.annotation.Nullable;

import com.mojang.serialization.MapCodec;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

/** 45-degree, single-sided carriage-door LCD; joins only along its horizontal screen axis. */
public final class DoorLcdBlock extends BaseEntityBlock {
    public static final MapCodec<DoorLcdBlock> CODEC = simpleCodec(DoorLcdBlock::new);
    public static final DirectionProperty FACING = BlockStateProperties.HORIZONTAL_FACING;

    public DoorLcdBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH));
    }

    @Override
    protected MapCodec<? extends BaseEntityBlock> codec() { return CODEC; }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<net.minecraft.world.level.block.Block,
            BlockState> builder) {
        builder.add(FACING);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        Direction clickedFace = context.getClickedFace();
        BlockState clickedState = context.getLevel()
                .getBlockState(context.getClickedPos().relative(clickedFace.getOpposite()));
        Direction facing;
        if (clickedState.is(this) && clickedFace.getAxis() != clickedState.getValue(FACING).getAxis()) {
            facing = clickedState.getValue(FACING);
        } else if (clickedFace.getAxis().isHorizontal()) {
            facing = clickedFace;
        } else {
            facing = context.getHorizontalDirection().getOpposite();
        }
        return defaultBlockState().setValue(FACING, facing);
    }

    @Override
    public RenderShape getRenderShape(BlockState state) {
        return RenderShape.INVISIBLE;
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new CeilingDisplayBlockEntity(pos, state);
    }

    @Override
    public void setPlacedBy(Level level, BlockPos pos, BlockState state,
            @Nullable LivingEntity placer, ItemStack stack) {
        super.setPlacedBy(level, pos, state, placer, stack);
        if (!level.isClientSide && placer instanceof Player player
                && level.getBlockEntity(pos) instanceof CeilingDisplayBlockEntity display) {
            display.setOwnerIfAbsent(player.getUUID());
        }
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos,
            CollisionContext context) {
        // The visible face is diagonal; a conservative volume flush to the wall and ceiling keeps
        // interaction predictable without pretending voxel collision can reproduce a 45-degree plane.
        return switch (state.getValue(FACING)) {
            case NORTH -> box(0, 4, 4, 16, 16, 16);
            case SOUTH -> box(0, 4, 0, 16, 16, 12);
            case EAST -> box(0, 4, 0, 12, 16, 16);
            case WEST -> box(4, 4, 0, 16, 16, 16);
            default -> box(0, 4, 4, 16, 16, 16);
        };
    }
}
