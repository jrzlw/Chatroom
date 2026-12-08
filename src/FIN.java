import java.io.*;
import java.text.SimpleDateFormat;

public class FIN {
    public File file;
    BufferedReader reader;
    SimpleDateFormat dateFormat = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss");
    FIN(String s) throws IOException
    {
        file=new File(s);if(!file.exists())file.createNewFile();
        reader= new BufferedReader(new FileReader(file));
    }
    public void Close() throws IOException
    {
        reader.close();
    }
    public Message Read()throws Exception
    {
        String s=reader.readLine();
        Message m=new Message("nothing");
        while(s!=null)
        {
            String[] t=s.split("\\$");
            if(t.length!=4){s=reader.readLine();continue;}
            m.content=t[0];
            m.sender=t[1];;
            m.id=Integer.parseInt(t[2]);
            m.sendTime=dateFormat.parse(t[3]);
            return m;
        }
        return null;
    }
}
