# For the supplied single east-facing carriage, once assembled and stopped.
execute unless dimension appletrain:valley run return fail
execute unless entity @s[gamemode=creative] run return fail
execute at @e[type=create:carriage_contraption,x=-54,y=112,z=5,dx=108,dy=3,dz=0,sort=nearest,limit=1] run tp @s ~-2.2 ~2 ~ -90 45
