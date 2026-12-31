// emei.h

int permit_recruit(object ob) {
    object me;

    me = this_object();

    if ((string)ob->query("gender") != "女性") {
        command("say 阿弥陀佛！我秀峨派不收男弟子。");
        command("say 施主若想学艺，可去嵩岳、玄武投师。");
        return 0;
    }

    if (ob->query("detach/秀峨派") ||
        ob->query("betrayer/秀峨派")) {
        command("say 你当年既然离开了秀峨派，今天又何必回来？");
        return 0;
    }

    if (ob->query("betrayer/times")) {
        command("say 你欺师灭主，背叛师门，这种人我们秀峨派不会收留的。");
        return 0;
    }

    if (ob->query("family/family_name") &&
        ob->query("family/family_name") != "秀峨派") {
        command("say 你已有名师指点，为何又来秀峨派？莫非你要叛师不成？");
        return 0;
    }

    if ((string)me->query("class") == "bonze" &&
        (string)ob->query("class") != "bonze") {
        command("say 阿弥陀佛！贫尼不收俗家弟子。");
        command("say 你若想继续学秀峨派的功夫，还是去找我俗家师妹吧。");
        return 0;
    }

    if ((int)ob->query("shen") < 0) {
        command("say 唉，你现在正入歧途，我怎能收你为徒？");
        return 0;
    }

    return 1;
}
