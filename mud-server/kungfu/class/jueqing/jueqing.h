int permit_recruit(object ob) {
    if (ob->query("detach/落情谷") || ob->query("betrayer/落情谷")) {
        command("say 你当年都已经离开了落情谷，何必又要回来？");
        return 0;
    }

    if (ob->query("betrayer/times")) {
        command("say 我们落情谷乃名门正派，决不收判师之徒！");
        return 0;
    }

    if (ob->query("family/family_name") &&
        ob->query("family/family_name") != "落情谷") {
        command("say 你既然已经有了名师指点，不好好学习，来我们落情谷作甚？");
        return 0;
    }

    return 1;
}
