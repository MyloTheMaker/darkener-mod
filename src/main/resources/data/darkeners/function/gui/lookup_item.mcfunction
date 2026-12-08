# As a player: put their chosen item id into storage darkeners:temp item (index 0 = player head)
scoreboard players add @s dk_skin 0
execute store result storage darkeners:temp n int 1 run scoreboard players get @s dk_skin
function darkeners:gui/lookup_macro with storage darkeners:temp
