package dlindustries.uk.daduncs.gui.sao;

import dlindustries.uk.daduncs.System;
import dlindustries.uk.daduncs.gui.Picker;
import dlindustries.uk.daduncs.gui.ConfigList;
import dlindustries.uk.daduncs.render.Draw;
import dlindustries.uk.daduncs.module.Category;
import dlindustries.uk.daduncs.module.Module;
import dlindustries.uk.daduncs.module.modules.client.ClickGUI;
import dlindustries.uk.daduncs.module.modules.client.Configs;
import dlindustries.uk.daduncs.module.setting.*;
import dlindustries.uk.daduncs.utils.Sounds;
import net.minecraft.client.gui.Click;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.screen.TitleScreen;
import net.minecraft.client.input.CharInput;
import net.minecraft.client.input.KeyInput;
import net.minecraft.text.Text;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.DoubleConsumer;

import static dlindustries.uk.daduncs.System.mc;
import static dlindustries.uk.daduncs.gui.sao.SaoArt.*;
import static org.lwjgl.glfw.GLFW.*;

public final class SaoGui extends Screen {
    private static final int WIDTH = 520, HEIGHT = 304, ROWS = 6, OPTIONS = 5;
    private static final Category[] TYPES = { Category.CLIENT, Category.RENDER, Category.SWORD,
            Category.MACE, Category.SPEAR, Category.CRYSTAL, Category.CART, Category.MISC };
    private final List<Control> controls = new ArrayList<>();
    private final List<Module> modules = System.INSTANCE.getModuleManager().getModules();
    private Category category = Category.CLIENT;
    private Module selected;
    private Setting<?> editing;
    private mode<?> choosing;
    private ConfigList configs;
    private int choiceStart, configScroll;
    private String previewName, previewHelp;
    private String query = "", draft = "", hint = "";
    private boolean searching;
    private int first, offset, focus = -1;
    private float scale, left, top, mx, my, listX;
    private long opened = java.lang.System.nanoTime(), changed = opened;
    private SaoArt a;
    private Control drag;
    private float heldScale;
    private double pressX;
    private Runnable decrease, increase, upperDecrease, upperIncrease;
    private static final int CONFIG_ROWS = 6;
    private record Control(float x, float y, float w, float h, Runnable action, DoubleConsumer slide) {
        boolean contains(double px, double py) {
            return px >= x && px < x+w && py >= y && py < y+h;
        }
        void set(double px) { slide.accept(Math.clamp((px-x)/w, 0, 1)); }
    }

    public SaoGui() { super(Text.literal("SAO")); }

    private boolean control(float x, float y, float w, float h, String help, Runnable action) {
        return register(new Control(x,y,w,h,action,null),help);
    }

    private boolean register(Control c, String help) {
        boolean hot = focus < 0 ? c.contains(mx,my) : controls.size() == focus;
        controls.add(c);
        if (hot) hint = help;
        return hot;
    }

    private void button(float x,float y,float w,float h,String label,String help,Runnable action) {
        boolean over = control(x,y,w,h,help,action);
        a.box(x,y,w,h,over ? AMBER : GLASS);
        a.center(a.fit(label,10,w-6),x+w/2,y+h/2,10,INK);
    }

    private void toggle(float x,float y,boolean on,String name,Runnable action) {
        boolean over = control(x,y,41,22,"Turn " + name + (on ? " off" : " on"),action);
        a.box(x,y,41,22,over ? AMBER : on ? GOLD : 0xffd7dde1);
        a.dot(x+(on ? 32 : 9),y+11,5,INK);
        a.center(on ? "On" : "Off",x+(on ? 14 : 27),y+11,10,INK);
    }

    private static float ease(long start) {
        float t = Math.clamp((java.lang.System.nanoTime()-start)/160000000f,0,1);
        return 1-(1-t)*(1-t)*(1-t);
    }

    @Override public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        // Map the full size slider into the space available at this Minecraft GUI scale.
        float fit = Math.min(width/(float)WIDTH,height/(float)HEIGHT);
        float base = Math.min(1.1f,fit*0.9f);
        float zoom = (ClickGUI.guiSize.getValueFloat()-100f)/50f;
        scale = base + zoom*(zoom<0 ? base*0.23f : Math.min(base*0.5f,fit*0.98f-base));
        if (drag!=null) scale=heldScale;
        if (scale <= 0) return;
        left = (width-WIDTH*scale)/2;
        top = (height-HEIGHT*scale)/2;
        mx = (mouseX-left)/scale;
        my = (mouseY-top)/scale;
        if (Picker.showing()) mx = my = -1;
        controls.clear();
        previewName = previewHelp = null;
        increase = decrease = upperDecrease = upperIncrease = null;
        hint = "Click a name for settings.   Use On / Off to switch it.";
        a = new SaoArt(context);
        a.box(0,0,width,height,ClickGUI.solidBackground.getValue() ? 0xff313941 : 0x65121c26);
        var stack = context.getMatrices();
        stack.pushMatrix();
        stack.translate(left,top);
        stack.scale(scale,scale);
        try {
            if (configs != null) {
                profiles(context);
            } else {
                content();
            }
            footer();
            if (focus >= 0 && focus < controls.size()) {
                Control f = controls.get(focus);
                Draw.shape(context,f.x-1,f.y-1,f.w+2,f.h+2,1,1.6f,0xff087da4);
            }
        } finally {
            stack.popMatrix();
            a = null;
        }
        Picker.render(context,0.016f,1);
    }

    private void content() {
        float rail = selected == null ? 170 : 5;
        listX = rail + 107;
        float slide = (1-ease(changed))*12;
        categories(rail);
        moduleList(listX + (selected == null ? slide : 0));
        if (selected == null) profile(6-(1-ease(opened))*12);
        else if (choosing!=null) choices(312+slide);
        else settings(312+slide);
    }

    private void categories(float x) {
        for (int i=0; i<TYPES.length; i++) {
            Category t = TYPES[i];
            float y = 27+i*32 - (1-ease(opened))*(i+1)*3;
            boolean chosen = query.isBlank() && category == t;
            String name = t.name.toString();
            boolean hot = control(x,y-15,94,30,"Show " + name + " modules",()->choose(t));
            int color = chosen ? GOLD : hot ? AMBER : GLASS;
            a.dot(x+15,y,15,0x49232b34);
            a.ring(x+15,y,15,1,chosen ? GOLD : WHITE);
            a.dot(x+15,y,12.8f,color);
            a.icon(t,x+15,y,INK);
            a.box(x+34,y-11,60,22,color);
            a.text(name,x+41,y,11,INK);
            if (chosen) a.pointer(x+94,y,1,GOLD);
        }
    }

    private void profile(float x) {
        a.box(x+2,13,148,250,0x48232b34);
        a.box(x,11,148,168,GLASS);
        a.pointer(x+148,27+32*indexOfCategory(),1,GLASS);
        String name = mc.player == null ? "Player" : mc.player.getName().getString();
        a.center(a.fit(name,14,130),x+74,29,14,INK);
        a.box(x+13,44,122,1,LINE);
        boolean[] active = new boolean[TYPES.length];
        int count = 0;
        for (Module m : modules) if (m.isEnabled() && !(m instanceof ClickGUI)) {
            count++;
            for (int i=0; i<TYPES.length; i++) if (m.getCategory() == TYPES[i]) active[i] = true;
        }
        a.portrait(x+74,104,active);
        a.center(count + (count == 1 ? " module on" : " modules on"),x+74,164,10,ASH);
        a.box(x,179,148,82,SILVER);
        a.dot(x+17,196,7,ASH);
        a.center("i",x+17,196,11,WHITE);
        if (previewName!=null) {
            a.text(a.fit(previewName,11,111),x+30,196,11,INK);
            a.paragraph(previewHelp,x+12,214,124,4);
            return;
        }
        a.text("Quick guide",x+30,196,12,INK);
        a.text("1   Pick a category.",x+12,216,10,INK);
        a.text("2   Click a module name.",x+12,231,10,INK);
        a.text("3   Change its settings.",x+12,246,10,INK);
    }

    private int indexOfCategory() {
        for (int i=0; i<TYPES.length; i++) if (TYPES[i]==category) return i;
        return 0;
    }

    private static String normal(String s) {
        return s.toLowerCase(Locale.ROOT).replace(" ","").replace("-","").replace("_","");
    }

    private List<Module> results() {
        if (query.isBlank()) return System.INSTANCE.getModuleManager().getModulesInCategory(category);
        String q = normal(query);
        return modules.stream().filter(m -> normal(m.getName().toString()).contains(q)).toList();
    }

    private static boolean switchable(Module m) {
        return !(m instanceof ClickGUI || m instanceof Configs);
    }

    private void moduleList(float x) {
        int w = selected == null ? 232 : 186;
        List<Module> list = results();
        first = Math.clamp(first,0,Math.max(0,list.size()-ROWS));
        boolean hot = control(x,11,w-26,26,"Search every category   /   Ctrl + F",this::search);
        a.box(x,11,w,26,searching ? AMBER : hot ? WHITE : GLASS);
        a.ring(x+13,23,5,1.6f,INK);
        a.line(INK,1.6f,x+16,26,x+21,31);
        String label = query.isEmpty() && !searching ? "Find a module" : query + (searching ? "|" : "");
        a.text(a.fit(label,11,w-60),x+29,24,11,INK);
        if (query.isEmpty()) a.center("Ctrl F",x+w-21,24,9,ASH);
        else button(x+w-26,11,26,26,"X","Clear search",()->choose(category));
        a.box(x,40,w,22,DARK);
        a.text((query.isBlank() ? category.name.toString() : "Search results") + "  /  " + list.size(),x+10,51,11,WHITE);
        if (list.isEmpty()) {
            a.box(x,64,w,51,GLASS);
            a.center("No modules found",x+w/2f,77,11,INK);
            button(x+5,89,w-10,22,"Clear search","Show this category",()->choose(category));
        }
        for (int i=0; i<ROWS && first+i<list.size(); i++) {
            Module m = list.get(first+i);
            String name = m.getName().toString();
            float y = 64+i*29;
            boolean toggle = switchable(m);
            boolean hover = control(x,y,toggle ? w-46 : w,27,
                    name+"   /   "+m.getDescription(),()->open(m));
            if (hover) {
                previewName = name;
                previewHelp = m instanceof ClickGUI ? "Change the menu style, size and sounds."
                        : m instanceof Configs ? "Save your settings or load a saved profile."
                        : m.getDescription().toString();
            }
            int fill = m==selected ? GOLD : hover ? AMBER : GLASS;
            a.box(x,y,w,27,fill);
            a.dot(x+13,y+13.5f,8,ASH);
            a.arrow(x+13,y+13.5f,1,WHITE);
            a.text(a.fit(name,11,w-(toggle ? 77 : 32)),x+26,y+13.5f,11,INK);
            if (toggle) toggle(x+w-44,y+2.5f,m.isEnabled(),name,m::toggle);
            if (m==selected) a.pointer(x+w,y+13.5f,1,GOLD);
        }
        pager(x,239,w,list.size(),ROWS,first,false);
    }

    private void pager(float x,float y,int w,int total,int visible,int start,boolean options) {
        if (total<=visible) return;
        a.box(x,y,w,22,DARK);
        if (start>0) button(x,y,45,22,"Up","Show previous rows",()->scroll(options,-visible));
        if (start+visible<total) button(x+w-45,y,45,22,"More","Show more rows",()->scroll(options,visible));
        a.center((start+1)+" - "+(start+visible)+" of "+total,x+w/2f,y+11,10,WHITE);
    }

    private void footer() {
        a.box(5,272,510,26,DARK);
        if (selected!=null) button(8,275,47,20,"Back","Back to categories",this::back);
        button(459,275,53,20,"Close","Return to the game",this::close);
        int x = selected==null ? 15 : 63;
        String msg = configs!=null ? "Click a profile to load it.   Double-click to rename it."
                : editing instanceof bind ? "Press a key or mouse button.   Delete clears.   Esc cancels."
                : editing instanceof string ? "Enter saves text.   Esc cancels."
                : searching ? "Type a module name.   Enter opens the first result.   Esc clears."
                : hint;
        a.text(a.fit(msg,10,450-x),x,285,10,WHITE);
    }

    private List<Setting<?>> options() {
        return selected.getSettings().stream().filter(Setting::isVisible)
                .filter(s -> !(selected instanceof ClickGUI && s instanceof bind b && b.isModuleKey())).toList();
    }

    private void settings(float x) {
        List<Setting<?>> list = options();
        offset = Math.clamp(offset,0,Math.max(0,list.size()-OPTIONS));
        a.box(x,11,203,49,GLASS);
        a.text(a.fit(selected.getName().toString(),13,142),x+9,24,13,INK);
        if (switchable(selected)) toggle(x+159,13,selected.isEnabled(),selected.getName().toString(),selected::toggle);
        a.paragraph(selected.getDescription().toString(),x+9,40,186,2);
        for (int i=0;i<OPTIONS && i+offset<list.size();i++)
            setting(list.get(i+offset),x,63+i*35);
        pager(x,239,203,list.size(),OPTIONS,offset,true);
    }

    private void profiles(DrawContext context) {
        int count = System.INSTANCE.getConfigManager().getConfigs().size();
        configScroll = Math.clamp(configScroll, 0, Math.max(0,count-CONFIG_ROWS));
        a.box(92,11,336,250,DARK);
        a.center("Saved profiles",260,28,14,WHITE);
        context.enableScissor(92,42,428,238);
        try {
            configs.render(context,92,42-configScroll*22,336,(int)mx,(int)my,1);
        } finally {
            context.disableScissor();
        }
        pager(92,239,336,count,CONFIG_ROWS,configScroll,true);
    }

    private int choiceCount() {
        return choosing.getMode().getDeclaringClass().getEnumConstants().length;
    }

    private void chooseValue(int index) {
        mode<?> setting = choosing;
        choosing = null;
        setting.setModeIndex(index);
        focus = -1;
        if (setting == ClickGUI.ui && !ClickGUI.ui.isMode(ClickGUI.Ui.SAO))
            mc.setScreen(ClickGUI.screen());
    }

    private void choices(float x) {
        String name = choosing==ClickGUI.ui ? "Choose a menu style" : choosing.getName().toString();
        a.box(x,11,203,49,GLASS);
        a.text(a.fit(name,12,185),x+9,25,12,INK);
        a.text("Click a choice or go back.",x+9,44,10,ASH);
        int count = choiceCount();
        for (int i=0;i<OPTIONS && choiceStart+i<count;i++) {
            int index = choiceStart+i;
            float y = 63+i*35;
            String label = choosing.getModeLabel(index);
            boolean active = choosing.getModeIndex()==index;
            boolean over = control(x,y,203,33,"Choose "+label,()->chooseValue(index));
            a.box(x,y,203,33,active ? GOLD : over ? AMBER : GLASS);
            a.ring(x+16,y+16,6,1.3f,INK);
            if (active) a.dot(x+16,y+16,3.3f,INK);
            a.text(a.fit(label,11,164),x+31,y+16,11,INK);
        }
        pager(x,239,203,count,OPTIONS,choiceStart,true);
    }

    private void setting(Setting<?> s,float x,float y) {
        String name = s == ClickGUI.ui ? "Menu style" : s.getName().toString();
        String help = s.getDescription()==null ? name : name+"   /   "+s.getDescription();
        a.box(x,y,203,33,GLASS);
        if (s instanceof number n) {
            slider(x,y,name,n.getMin(),n.getMax(),n.getValue(),n.getValue(),n.getIncrement(),n::setValue,null);
        } else if (s instanceof range r) {
            slider(x,y,name,r.getMin(),r.getMax(),r.getMinValue(),r.getMaxValue(),r.getIncrement(),
                    v->r.setMinValue(Math.min(v,r.getMaxValue())),v->r.setMaxValue(Math.max(v,r.getMinValue())));
        } else if (s instanceof bool b) {
            a.text(a.fit(name,11,141),x+9,y+16,11,INK);
            toggle(x+155,y+5,b.getValue(),name,b::toggle);
        } else if (s instanceof Status status) {
            a.text(a.fit(name,10,185),x+9,y+9,10,ASH);
            a.text(a.fit(status.value().text(),11,185),x+9,y+22,11,INK);
        } else if (s instanceof bind b) {
            a.text(a.fit(b.isModuleKey() ? "Shortcut" : name,10,72),x+7,y+16,10,INK);
            button(x+81,y+5,65,23,editing==b ? "Press key" : b.getKeyName(),help,()->editing=b);
            if (b.isModuleKey()) button(x+148,y+5,51,23,b.isHold() ? "Hold" : "Toggle",
                    "Hold the shortcut or press it once",()->b.setHold(!b.isHold()));
        } else {
            String value;
            Runnable action;
            if (s instanceof mode<?> m) {
                value = m.getModeLabel();
                action = () -> {
                    choosing = m;
                    choiceStart = Math.min(m.getModeIndex(),Math.max(0,choiceCount()-OPTIONS));
                    focus = -1;
                };
                if (m==ClickGUI.ui) help = "Choose your menu style";
            } else if (s instanceof string t) {
                value = editing==s ? draft+"|" : t.getValue().isEmpty() ? "Type here" : t.getValue();
                action = ()->{editing=t; draft=t.getValue();};
            } else if (s instanceof colour c) {
                value = "Pick color";
                action = ()->Picker.open(c,width/2,height/2);
            } else if (s instanceof button b) {
                value = b.getButtonLabel();
                action = b::trigger;
            } else return;
            boolean hot = control(x,y,203,33,help,action);
            if (hot || editing==s) a.box(x,y,203,33,AMBER);
            a.text(a.fit(name,10,180),x+9,y+9,10,ASH);
            a.text(a.fit(value,11,170),x+9,y+22,11,INK);
            if (s instanceof colour c) a.dot(x+184,y+16,9,c.getPicked());
            else a.arrow(x+189,y+16,1,ASH);
        }
    }

    private static String num(double n) { return BigDecimal.valueOf(n).stripTrailingZeros().toPlainString(); }

    private void slider(float x,float y,String name,double min,double max,double lo,double hi,double step,
                        DoubleConsumer low,DoubleConsumer high) {
        String value = num(lo)+(high==null ? "" : " - "+num(hi));
        double span = max>min ? max-min : 1;
        float l = (float)((lo-min)/span), h = (float)((hi-min)/span);
        // Keep the thumb grabbed at mouse-down, even if the pointer overshoots the other end.
        boolean over = register(new Control(x+9,y,185,33,()->{},t->{
            boolean upper = high!=null && (pressX-x-9)/185 >= (l+h)/2;
            (upper ? high : low).accept(min+t*(max-min));
        }),
                name+"   /   Drag or use arrow keys   /   "+num(min)+" to "+num(max));
        if (over) {
            decrease = ()->low.accept(lo-step);
            increase = ()->low.accept(lo+step);
            if (high!=null) {
                upperDecrease = ()->high.accept(hi-step);
                upperIncrease = ()->high.accept(hi+step);
                hint=name+"   /   Drag either end. Shift + arrows adjust the upper end.";
            }
        }
        a.text(a.fit(name,10,110),x+9,y+10,10,INK);
        a.center(a.fit(value,10,72),x+157,y+10,10,INK);
        a.box(x+9,y+22,185,3,LINE);
        float start = high==null ? 0 : l;
        a.box(x+9+185*start,y+22,185*(h-start),3,GOLD);
        if (high!=null) a.dot(x+9+185*l,y+23.5f,4,INK);
        a.dot(x+9+185*h,y+23.5f,over ? 5 : 4,INK);
    }

    private void choose(Category c) {
        category=c;
        first=0;
        query="";
        searching=false;
        open(null);
    }

    private void open(Module m) {
        selected=m;
        choosing=null;
        configs=m instanceof Configs ? new ConfigList() : null;
        configScroll=0;
        searching=false;
        offset=0;
        focus=-1;
        changed=java.lang.System.nanoTime();
    }

    private void search() {
        open(null);
        searching=true;
        first=0;
    }

    private void back() {
        if (choosing!=null) { choosing=null; focus=-1; }
        else if (selected!=null) open(null);
        else if (searching || !query.isEmpty()) choose(category);
        else close();
    }

    private void scroll(boolean settings,int steps) {
        focus=-1;
        if (configs!=null) configScroll=Math.clamp(configScroll+steps,0,Math.max(0,System.INSTANCE.getConfigManager().getConfigs().size()-CONFIG_ROWS));
        else if (settings && choosing!=null) choiceStart=Math.clamp(choiceStart+steps,0,Math.max(0,choiceCount()-OPTIONS));
        else if (settings && selected!=null) offset=Math.clamp(offset+steps,0,Math.max(0,options().size()-OPTIONS));
        else first=Math.clamp(first+steps,0,Math.max(0,results().size()-ROWS));
    }

    @Override public boolean mouseScrolled(double x,double y,double dx,double dy) {
        if (Picker.showing() || dy==0 || editing!=null) return true;
        int step = dy>0 ? -1 : 1;
        float px = (float)(x-left)/scale;
        if (configs==null && px<listX && px>=listX-107)
            choose(TYPES[Math.floorMod(indexOfCategory()+step,TYPES.length)]);
        else scroll(px>=306 && selected!=null,step);
        return true;
    }

    private void commit() {
        if (editing instanceof string s) s.setValue(draft);
        editing=null;
        searching=false;
    }

    @Override public boolean mouseClicked(Click click, boolean doubled) {
        if (Picker.showing()) {
            Picker.click((int)click.x(),(int)click.y(),click.button());
            return true;
        }
        if (editing instanceof bind b && click.button()!=0) {
            b.setKey(click.button());
            editing=null;
            return true;
        }
        focus=-1;
        commit();
        if (click.button()==1) { back(); return true; }
        if (click.button()!=0 || scale<=0) return true;
        double x=(click.x()-left)/scale, y=(click.y()-top)/scale;
        if (configs!=null && x>=92 && x<428 && y>=42 && y<238) {
            configs.click((int)x,(int)y);
            return true;
        }
        for (Control c : controls) if (c.contains(x,y)) {
            if (c.slide!=null) {
                pressX=x;
                drag=c;
                heldScale=scale;
                c.set(x);
            }
            else { Sounds.play(Sounds.CLICK); c.action.run(); }
            return true;
        }
        return true;
    }

    @Override public boolean mouseDragged(Click click,double dx,double dy) {
        if (Picker.showing()) Picker.drag((int)click.x(),(int)click.y());
        else if (drag!=null) drag.set((click.x()-left)/scale);
        return true;
    }

    @Override public boolean mouseReleased(Click click) {
        drag=null;
        Picker.release();
        return true;
    }

    @Override public boolean keyPressed(KeyInput input) {
        int k=input.key();
        boolean enter=k==GLFW_KEY_ENTER || k==GLFW_KEY_KP_ENTER;
        if (Picker.showing()) {
            if (!Picker.pressed(k,input.modifiers()) && k==GLFW_KEY_ESCAPE) Picker.close();
        } else if (configs!=null && configs.pressed(k,input.modifiers())) {
            return true;
        } else if (editing instanceof bind b) {
            if (k!=GLFW_KEY_ESCAPE) b.setKey(k==GLFW_KEY_DELETE || k==GLFW_KEY_BACKSPACE ? GLFW_KEY_UNKNOWN : k);
            editing=null;
        } else if (editing!=null || searching) {
            if (k==GLFW_KEY_ESCAPE) {
                editing=null;
                if (searching) choose(category);
            } else if (enter) {
                if (searching && !results().isEmpty()) open(results().get(first));
                else commit();
            } else if (k==GLFW_KEY_BACKSPACE) {
                if (searching) { query=erase(query); first=0; }
                else draft=erase(draft);
            }
        } else if (k==GLFW_KEY_ESCAPE) back();
        else if (k==GLFW_KEY_S && (input.modifiers()&GLFW_MOD_CONTROL)!=0) {
            if (configs!=null) configs.save(); else new ConfigList().save();
        }
        else if (configs==null && k==GLFW_KEY_F && (input.modifiers()&GLFW_MOD_CONTROL)!=0) search();
        else if (!controls.isEmpty()) {
            if ((k==GLFW_KEY_LEFT || k==GLFW_KEY_RIGHT) && decrease!=null) {
                boolean upper = upperDecrease!=null && (input.modifiers() & GLFW_MOD_SHIFT)!=0;
                if (k==GLFW_KEY_LEFT) (upper ? upperDecrease : decrease).run();
                else (upper ? upperIncrease : increase).run();
            } else if (k==GLFW_KEY_TAB || k==GLFW_KEY_DOWN || k==GLFW_KEY_UP) {
                boolean prev=k==GLFW_KEY_UP || k==GLFW_KEY_TAB && (input.modifiers()&GLFW_MOD_SHIFT)!=0;
                focus=Math.floorMod((focus<0 && prev ? 0 : focus)+(prev ? -1 : 1),controls.size());
            } else if (enter && focus>=0 && focus<controls.size()) controls.get(focus).action.run();
        }
        return true;
    }

    private static String erase(String s) {
        return s.isEmpty() ? s : s.substring(0,s.offsetByCodePoints(s.length(),-1));
    }

    @Override public boolean charTyped(CharInput input) {
        if (!input.isValidChar()) return false;
        String s=input.asString();
        if (Picker.showing()) Picker.type(s);
        else if (configs!=null) configs.type(s);
        else if (searching && query.length()<40) { query+=s; first=0; }
        else if (editing instanceof string && draft.length()<256) draft+=s;
        return true;
    }

    @Override public void close() {
        commit();
        Picker.close();
        System.INSTANCE.getModuleManager().getModule(ClickGUI.class).setEnabledStatus(false);
        ClickGUI.uiSound(Sounds.CLOSE);
        mc.setScreen(System.INSTANCE.previousScreen instanceof TitleScreen ? null : System.INSTANCE.previousScreen);
        System.INSTANCE.previousScreen=null;
    }

    @Override public void renderBackground(DrawContext g,int x,int y,float delta) {}
    @Override public void renderInGameBackground(DrawContext g) {}
    @Override protected void applyBlur(DrawContext g) {}
    @Override protected void renderDarkening(DrawContext g) {}
    @Override public boolean shouldPause() { return false; }
}
