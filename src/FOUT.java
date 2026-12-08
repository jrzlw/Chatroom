import java.io.*;
import java.text.SimpleDateFormat;

public class FOUT {
    public File file;
    public BufferedWriter writer;
    SimpleDateFormat dateFormat = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss");
    FOUT(String s) throws IOException
    {
        file=new File(s);if(!file.exists())file.createNewFile();
        writer= new BufferedWriter(new FileWriter(file,true));

    }
    public void Close() throws IOException
    {
        writer.close();
    }
    public void Write(Message s)throws IOException
    {
        String tmp=s.content;
        tmp+="$";tmp+=s.sender;
        tmp+="$";tmp+=s.id;
        tmp+="$";tmp+=dateFormat.format(s.sendTime);
        writer.write(tmp+"\n");
        writer.flush();
    }
}
