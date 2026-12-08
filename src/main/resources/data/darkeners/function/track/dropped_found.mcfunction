$scoreboard players set @a[scores={dk_state=1,dk_id=$(id)}] dk_found 1
$scoreboard players set @a[scores={dk_state=1,dk_id=$(id)}] dk_missing 0
$tp @a[scores={dk_state=1,dk_id=$(id)}] @s
