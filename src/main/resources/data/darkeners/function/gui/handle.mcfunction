# Runs as a player whose dk_pick trigger fired.
scoreboard players operation #v dk_next = @s dk_pick
scoreboard players set @s dk_pick 0
execute unless entity @s[tag=dk_gui] run return 0
execute if score #v dk_next matches 1..1332 run function darkeners:gui/choose
execute if score #v dk_next matches 10001..10026 run function darkeners:gui/letter
execute if score #v dk_next matches 20001 run function darkeners:gui/next
execute if score #v dk_next matches 20002 run function darkeners:gui/prev
execute if score #v dk_next matches 30001 run function darkeners:gui/random
execute if score #v dk_next matches 30002 run function darkeners:gui/reset
execute if score #v dk_next matches 30003 run function darkeners:gui/first_page
