int welcome(object ob) {
    if (ob->query("detach/毒星派") || ob->query("betrayer/毒星派")) {
        command("say 哈哈！想来想去都是我们毒星派好吧！");
        return 0;
    }

    if (ob->query("betrayer/times")) {
        command("say 没关系，你虽然叛过几次师，不过最后终于弃暗投明，可喜可贺！");
        return 0;
    }

    if (ob->query("family/family_name") &&
        ob->query("family/family_name") != "毒星派") {
        command("say 呵呵，好啊！" + ob->query("family/family_name") +
            "算什么！");
        return 0;
    }

    return 1;
}
