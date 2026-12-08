scoreboard players add @a dk_state 0
scoreboard players add @a dk_id 0
scoreboard players add @a dk_prev 0
scoreboard players add @a dk_seen 0
scoreboard players add @a dk_missing 0
scoreboard players add @a dk_held 0
scoreboard players add @a dk_stale 0
scoreboard players add @a dk_skin 0
execute as @a[scores={dk_pick=1..}] at @s run function darkeners:gui/handle
scoreboard players enable @a[tag=dk_gui] dk_pick
execute as @a[scores={dk_seen=0}] at @s run function darkeners:return/init_player
execute as @a[tag=darkener,scores={dk_state=0}] at @s if dimension minecraft:overworld run function darkeners:transform/out
execute as @a[scores={dk_state=1}] unless entity @s[tag=darkener] at @s run function darkeners:transform/check_cancel
# Carrier left the Overworld holding a Darkener head (inventory is swapped in dark worlds): restore it now
execute as @a[scores={dk_held=1..}] at @s unless dimension minecraft:overworld run function darkeners:transform/carrier_left
# Back in the Overworld: remove any stale head left in the Overworld inventory
execute as @a[scores={dk_stale=1..}] at @s if dimension minecraft:overworld run function darkeners:transform/clear_stale
# Re-detect held heads each Overworld tick (track/update sets dk_held again if still holding)
scoreboard players set @a[scores={dk_held=1..}] dk_held 0
gamemode spectator @a[scores={dk_state=1}]
execute as @a[scores={dk_state=1}] at @s run function darkeners:track/update
execute as @a[scores={dk_state=1}] at @s run function darkeners:track/check_restore_holder
execute as @e[type=minecraft:item,tag=darkener_item] at @s run function darkeners:track/check_restore_item
# dk_state=0: a Darkener who just transformed on arrival must not pick up their own freshly spawned head
execute as @a[scores={dk_seen=1,dk_prev=0,dk_state=0}] at @s if dimension minecraft:overworld run function darkeners:return/arrived
execute as @a at @s if dimension minecraft:overworld run scoreboard players set @s dk_prev 1
execute as @a at @s unless dimension minecraft:overworld run scoreboard players set @s dk_prev 0
