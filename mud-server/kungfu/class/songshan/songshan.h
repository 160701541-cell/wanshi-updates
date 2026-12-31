int permit_recruit(object ob) {
    //command("say 对不起，我中岳派不对外收徒。");
    // return 0;
    if (ob->query("detach/中岳派") || ob->query("betrayer/中岳派")) {
        command("say 你当年都已经离开了中岳派，何必又要回来？");
        return 0;
    }

    if (ob->query("betrayer/times")) {
        command("say 我们中岳派乃名门正派，决不收叛师之徒！");
        return 0;
    }

    if (ob->query("family/family_name") &&
        ob->query("family/family_name") != "中岳派") {
        command("say 你既然已经有了名师指点，不好好学习，来我们中岳派作甚？");
        return 0;
    }

    return 1;
}
