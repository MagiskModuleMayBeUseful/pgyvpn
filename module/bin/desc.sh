# Updates the module list description in module.prop. The caller sets MODDIR.
set_module_desc() {
    [ -n "$MODDIR" ] || return 0
    prop="$MODDIR/module.prop"
    [ -f "$prop" ] || return 0
    desc="$1"
    cur=$(sed -n 's/^description=//p' "$prop" 2>/dev/null | head -n 1)
    [ "$cur" = "$desc" ] && return 0
    tmp="$prop.tmp.$$"
    if grep -v '^description=' "$prop" > "$tmp" 2>/dev/null; then
        printf 'description=%s\n' "$desc" >> "$tmp" 2>/dev/null \
            && mv -f "$tmp" "$prop" 2>/dev/null && return 0
    fi
    rm -f "$tmp" 2>/dev/null
}
