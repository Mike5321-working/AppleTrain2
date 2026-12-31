# Run as an operator on the falls overlook, on a fresh Valley bridge.
execute unless dimension appletrain:valley run return run tellraw @s {"text":"请先执行 /appletrain:ride falls","color":"yellow"}
execute unless entity @s[x=0,y=112,z=0,distance=..24] run return run tellraw @s {"text":"请先回到瀑布桥中央","color":"yellow"}
execute unless loaded -53 112 -8 run return fail
execute unless loaded -53 112 8 run return fail
execute unless loaded 53 112 -8 run return fail
execute unless loaded 53 112 8 run return fail
# Span between the existing bridge girders. Never replace existing blocks.
fill -49 110 -8 -47 110 8 minecraft:deepslate_bricks keep
fill -25 110 -8 -23 110 8 minecraft:deepslate_bricks keep
fill -1 110 -8 1 110 8 minecraft:deepslate_bricks keep
fill 23 110 -8 25 110 8 minecraft:deepslate_bricks keep
fill 47 110 -8 49 110 8 minecraft:deepslate_bricks keep
fill -53 110 -5 53 110 -5 minecraft:deepslate_bricks keep
fill -53 110 5 53 110 5 minecraft:deepslate_bricks keep
fill -53 111 -6 53 111 -4 minecraft:stone_bricks keep
fill -53 111 4 53 111 6 minecraft:stone_bricks keep
fill -41 111 -3 -23 111 3 minecraft:spruce_planks keep
fill 23 111 -3 41 111 3 minecraft:spruce_planks keep
fill -41 111 0 41 111 0 minecraft:dark_oak_planks keep
fill -53 112 -5 53 112 -5 create:track[shape=xo] keep
fill -53 112 5 53 112 5 create:track[shape=xo] keep
# Relative targeting offsets, independent station UUIDs generated on placement.
setblock -32 112 -2 create:track_station{TargetTrack:[I;0,0,-3],TargetDirection:0b,Ortho:1b} keep
setblock -32 112 2 create:track_station{TargetTrack:[I;0,0,3],TargetDirection:0b,Ortho:1b} keep
setblock 32 112 -2 create:track_station{TargetTrack:[I;0,0,-3],TargetDirection:1b,Ortho:1b} keep
setblock 32 112 2 create:track_station{TargetTrack:[I;0,0,3],TargetDirection:1b,Ortho:1b} keep
tellraw @s {"text":"已尝试铺设双线，已占用的位置保持原状。执行 /function appletrain:platform 前往西站。","color":"aqua"}
# A raised viewing deck clear of the rolling stock, with steps at either end.
fill -7 112 0 5 112 2 minecraft:dark_oak_planks keep
fill -6 113 0 4 113 2 minecraft:spruce_planks keep
setblock -8 112 0 minecraft:spruce_stairs[facing=east] keep
setblock 6 112 0 minecraft:spruce_stairs[facing=west] keep
setblock -7 113 0 minecraft:spruce_stairs[facing=east] keep
setblock 5 113 0 minecraft:spruce_stairs[facing=west] keep
fill -7 111 1 5 111 2 minecraft:dark_oak_planks keep
