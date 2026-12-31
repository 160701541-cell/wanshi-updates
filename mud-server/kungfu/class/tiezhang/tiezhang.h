// check recruit

int permit_recruit(object ob) {
    if (ob->query("detach/铁砂帮") || ob->query("betrayer/铁砂帮")) {
        command("say 你当年既然已经离开本帮，现在干嘛又要回来？");
        return 0;
    }

    if (ob->query("betrayer/times")) {
        command("say 我铁砂帮虽然不是名门正派，但是你这样的背信弃义之徒还是不会要的！");
        return 0;
    }

    if (ob->query("family/family_name") &&
        ob->query("family/family_name") != "铁砂帮" &&
        ob->query("family/family_name") != "落情谷" &&
        ob->query("family/master_name") != "裘千尺") {
        command("say 你既然已经有了名师指点，还来我们铁砂帮干嘛？");
        return 0;
    }

    return 1;
}
