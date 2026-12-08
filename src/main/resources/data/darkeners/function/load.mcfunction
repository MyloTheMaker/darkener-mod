scoreboard objectives add dk_state dummy
scoreboard objectives add dk_id dummy
scoreboard objectives add dk_next dummy
scoreboard objectives add dk_prev dummy
scoreboard objectives add dk_seen dummy
scoreboard objectives add dk_found dummy
scoreboard objectives add dk_missing dummy
scoreboard objectives add dk_range dummy
scoreboard objectives add dk_held dummy
scoreboard objectives add dk_stale dummy
scoreboard objectives add dk_skin dummy
scoreboard objectives add dk_letter dummy
scoreboard objectives add dk_page dummy
scoreboard objectives add dk_pick trigger
function darkeners:gui/data/build
scoreboard players add #next dk_next 0
scoreboard players add #range dk_range 0
execute unless score #range dk_range matches 1.. run scoreboard players set #range dk_range 16
tellraw @a {"text":"[Darkeners] v4 loaded: inventory tracking and delayed recovery enabled.","color":"dark_aqua"}
