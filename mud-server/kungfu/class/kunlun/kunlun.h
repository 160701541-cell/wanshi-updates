// kunlun.h

int permit_recruit(object ob) {
    if (ob->query("detach/玉虚派") ||
        ob->query("betrayer/玉虚派")) {
        command("say 亏你还有脸回我玉虚山？给我滚开！");
        return 0;
    }

    if (ob->query("betrayer/times")) {
        command("say 阁下不忠不信，我最痛恨你这种人了。");
        return 0;
    }

    if (ob->query("family/family_name") &&
        ob->query("family/family_name") != "玉虚派") {
        command("say 阁下既有了名师指点，还来我们玉虚派做什么？");
        return 0;
    }

    return 1;
}
