int permit_recruit(object ob) {
    if (ob->query("detach/青竹帮") || ob->query("betrayer/青竹帮")) {
        command("say 嘿嘿，你当初走的时候是怎么说的？");
        return 0;
    }

    if (ob->query("betrayer/times")) {
        command("say 我们青竹帮行事堂堂正正，绝不接纳叛师之徒。");
        return 0;
    }

    if (ob->query("family/family_name")
        && ob->query("family/family_name") != "青竹帮") {
        command("say 你既然已经有了名师指点，还来我们青竹帮干什么？");
        return 0;
    }
    return 1;
}
