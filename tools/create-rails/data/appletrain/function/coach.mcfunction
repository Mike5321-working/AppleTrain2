# Only in the fresh south-west assembly bay. Keep the track outside the glue volume.
execute unless dimension appletrain:valley run return fail
execute unless entity @s[x=-32,y=112,z=2,distance=..12] run return fail
execute unless block -32 112 2 create:track_station run return fail
execute unless block -33 112 5 create:track[shape=xo] run return fail
execute unless block -39 112 5 create:track[shape=xo] run return fail
execute if entity @e[type=create:carriage_contraption,x=-40,y=113,z=4,distance=..24] run return fail
execute unless blocks -40 113 4 -32 118 6 -40 300 4 all run return run tellraw @s {"text":"请先清空西站南侧装配区。","color":"yellow"}
setblock -33 113 5 create:small_bogey[axis=x] keep
setblock -39 113 5 create:small_bogey[axis=x] keep
fill -40 114 4 -32 114 6 minecraft:dark_oak_planks keep
fill -40 115 4 -40 117 4 minecraft:stripped_spruce_log keep
fill -40 115 6 -40 117 6 minecraft:stripped_spruce_log keep
fill -32 115 4 -32 117 4 minecraft:stripped_spruce_log keep
fill -32 115 6 -32 117 6 minecraft:stripped_spruce_log keep
fill -40 118 4 -32 118 6 minecraft:oxidized_cut_copper_slab keep
fill -39 115 6 -33 115 6 minecraft:spruce_slab keep
setblock -33 115 5 create:controls[facing=west] keep
setblock -34 115 5 create:red_seat keep
setblock -36 115 5 create:blue_seat keep
setblock -38 115 5 create:red_seat keep
setblock -39 115 5 create:controls[facing=east] keep
summon create:super_glue -35.5 113 5.5 {From:[-4.5d,0d,-1.5d],To:[4.5d,6d,1.5d]}
tp @s -33.5 112 0.5 -45 23
tellraw @s {"text":"右键前方车站，创建新列车，再点击组装。","color":"aqua"}
