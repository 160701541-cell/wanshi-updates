// qizong.h

int permit_recruit(object ob) {
    if (ob->query("family/family_name") == "莲峰派") {
        command("say 哼，你还是跟着伪君子他们学习什么"
            "气宗的武功吧。");
        return 0;
    }

    if (ob->query("detach/莲峰剑宗") ||
        ob->query("betrayer/莲峰剑宗")) {
        command("say 莲峰派自今未成收过破门弟子！");
        return 0;
    }

    if (ob->query("betrayer/times")) {
        command("say 莲峰派讲究的就是信义，你这判师之人焉能理解？");
        return 0;
    }

    if (ob->query("family/family_name") &&
        ob->query("family/family_name") != "莲峰剑宗") {
        command("say 你既有了名师指点，还何必来我们莲峰派！");
        return 0;
    }

    return 1;
}
